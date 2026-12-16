package com.rex.rexy.feature.library

import android.net.Uri
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToNode
import androidx.test.espresso.Espresso.pressBack
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.data.metadata.MusicMetadata
import com.rex.rexy.ui.theme.RexyTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class LibraryRefreshNavigationTest {
    @get:Rule val compose = createComposeRule()

    @Test fun metadataRenameKeepsArtistDestinationAndScrollUntilBack() {
        val destination = LibraryRoute("artistTracks", "Original artist")
        val route = mutableStateOf(destination)
        val songs = mutableStateOf((0..70).map { index ->
            val title = "Track %02d".format(index)
            LocalSong(index.toLong(), title, "Unknown artist", 60_000L,
                Uri.parse("content://media/external/audio/media/$index"),
                enrichedMetadata = MusicMetadata("recording-$index", title, destination.collection,
                    emptyList(), null, null, null, null))
        })
        compose.setContent {
            RexyTheme(darkTheme = false) {
                LibraryScreen(
                    route = route.value,
                    localSongs = songs.value,
                    active = true,
                    permissionGranted = true,
                    isLoading = false,
                    hasError = false,
                    onRequestMusicPermission = {},
                    onRouteChange = { route.value = it },
                    currentSong = null,
                    isPlaying = false,
                    activeCollectionId = null,
                    onToggleCollection = { _, _ -> },
                    onShuffleCollection = { _, _ -> },
                    onCollectionTrackSelected = { _, _, _ -> },
                    onSongSelected = { _, _ -> }
                )
            }
        }

        compose.waitUntil(5_000) {
            compose.onAllNodesWithText("Track 00").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Track 55"))
        compose.onNodeWithText("Track 55").assertIsDisplayed()

        compose.runOnIdle {
            songs.value = songs.value.map {
                it.copy(enrichedMetadata = it.enrichedMetadata?.copy(artist = "Updated artist"))
            }
        }
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText("Updated artist").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("Track 55").assertIsDisplayed()
        compose.runOnIdle { assertEquals(destination, route.value) }

        pressBack()
        compose.onNodeWithText("Artists").assertIsDisplayed()
        compose.runOnIdle { assertEquals(destination.parent, route.value) }
    }
}
