package com.rex.rexy.feature.library

import android.content.ContentValues
import android.net.Uri
import android.provider.MediaStore
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.espresso.Espresso.pressBack
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.rex.rexy.data.local.FavoritesStore
import com.rex.rexy.data.local.PlaylistStore
import com.rex.rexy.data.local.musicReadPermission
import com.rex.rexy.data.settings.Appearance
import com.rex.rexy.data.settings.RexySettings
import com.rex.rexy.feature.onboarding.OnboardingStage
import com.rex.rexy.feature.onboarding.OnboardingState
import com.rex.rexy.ui.app.RexyApp
import com.rex.rexy.ui.navigation.RexyBottomChrome
import com.rex.rexy.ui.theme.RexyTheme
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@SdkSuppress(minSdkVersion = 29)
class LibraryNavigationTest {
    @get:Rule val compose = createComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext

    @Test fun libraryDestinationsInLight() = exerciseLibrary(Appearance.Light)

    @Test fun libraryDestinationsInDark() = exerciseLibrary(Appearance.Dark)

    @Test fun emptyMediaPagesInBothThemes() {
        var route by mutableStateOf(LibraryRoute())
        var dark by mutableStateOf(false)
        compose.setContent {
            LaunchedEffect(Unit) { FavoritesStore.updateLibrary(app, emptyList()) }
            RexyTheme(darkTheme = dark) {
                LibraryScreen(
                    route = route,
                    localSongs = emptyList(),
                    active = true,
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
                    onSongSelected = { _, _ -> }
                )
            }
        }

        for (darkTheme in listOf(false, true)) {
            compose.runOnIdle { dark = darkTheme }
            for ((page, message) in listOf(
                "Songs" to "No local music found.",
                "Albums" to "No albums found.",
                "Artists" to "No artists found.",
                "History" to "Your recently played songs will appear here."
            )) {
                text(page).performScrollTo().performClick()
                awaitText(message)
                pressBack()
                text("Library").assertIsDisplayed()
            }
        }
    }

    private fun exerciseLibrary(appearance: Appearance) {
        instrumentation.uiAutomation.grantRuntimePermission(app.packageName, musicReadPermission)
        OnboardingState.save(app, OnboardingStage.Complete)
        RexySettings.setAutoFetchLyrics(app, false)
        val fixture = publishSong()
        val playlists = mutableListOf<String>()
        try {
            val dark = appearance == Appearance.Dark
            var compact by mutableStateOf(true)
            compose.setContent {
                RexyTheme(darkTheme = dark) {
                    Box(if (compact) Modifier.heightIn(max = 500.dp) else Modifier) {
                        RexyApp(false, dark, appearance, onAppearanceChange = {})
                    }
                }
            }
            tab("Library").performClick()
            tab("Library").assertIsDisplayed()

            open("Playlists")
            awaitText("Create a playlist to collect songs you want to hear together.")
            backToRoot()

            open("Songs")
            val list = compose.onNode(hasScrollToIndexAction())
            awaitText("Shuffle")
            list.performScrollToNode(hasText(SONG))
            listRow(SONG).performClick()
            compose.waitUntil(15_000) { miniPlayer().isDisplayed() }
            backToRoot()
            val compactPlayerTop = miniPlayer().getUnclippedBoundsInRoot().top

            list.performScrollToIndex(1)
            // History ends the shared panel. Scroll through the bottom padding to clear the floating player.
            val viewportHeight = list.fetchSemanticsNode().size.height.toFloat()
            list.performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, viewportHeight) }
            val rootHistory = text("History").getUnclippedBoundsInRoot().top
            compose.mainClock.autoAdvance = false
            try {
                text("History").performClick()
                compose.mainClock.advanceTimeBy(100)
                val movingPlayerTop = miniPlayer().getUnclippedBoundsInRoot().top
                assertTrue(movingPlayerTop > compactPlayerTop && movingPlayerTop < compactPlayerTop + playerTravel)
            } finally {
                compose.mainClock.autoAdvance = true
            }
            assertDetailPlayer(compactPlayerTop)
            backToRoot()
            assertEquals(rootHistory.value, text("History").getUnclippedBoundsInRoot().top.value, 1f)

            compose.runOnIdle { compact = false }
            val rootPlayerTop = miniPlayer().getUnclippedBoundsInRoot().top
            open("Favorites")
            awaitText("Tap the heart beside a song in Now Playing to save it here.")
            assertDetailPlayer(rootPlayerTop)
            backToRoot()

            open("Songs")
            assertDetailPlayer(rootPlayerTop)
            backToRoot()

            for ((page, group) in listOf("Albums" to ALBUM, "Artists" to ARTIST)) {
                open(page)
                assertDetailPlayer(rootPlayerTop)
                list.performScrollToNode(hasText(group))
                val groupRow = listRow(group)
                val groupTop = groupRow.getUnclippedBoundsInRoot().top
                groupRow.performClick()
                compose.onNode(hasText(group) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
                    .assertIsDisplayed()
                assertDetailPlayer(rootPlayerTop)
                pressBack()
                assertDetailPlayer(rootPlayerTop)
                assertEquals(groupTop.value, groupRow.getUnclippedBoundsInRoot().top.value, 1f)
                backToRoot()
            }

            runBlocking {
                repeat(16) { index -> playlists += PlaylistStore.create(app, "Library navigation $index") }
            }
            open("Playlists")
            assertDetailPlayer(rootPlayerTop)
            val playlistName = "Library navigation 0"
            list.performScrollToNode(hasText(playlistName))
            val playlistTop = text(playlistName).getUnclippedBoundsInRoot().top
            text(playlistName).performClick()
            awaitText("Add songs to start this playlist.")
            assertDetailPlayer(rootPlayerTop)
            compose.onNodeWithContentDescription("Back").performClick()
            assertDetailPlayer(rootPlayerTop)
            assertEquals(playlistTop.value, text(playlistName).getUnclippedBoundsInRoot().top.value, 1f)
            backToRoot()

            tab("Search").performClick()
            tab("Library").performClick()
            tab("Library").assertIsDisplayed()
            text("History").assertIsDisplayed()
            compose.onNodeWithContentDescription("Back").assertDoesNotExist()
            assertEquals(rootPlayerTop.value, miniPlayer().getUnclippedBoundsInRoot().top.value, 1f)
        } finally {
            runBlocking { playlists.forEach { PlaylistStore.delete(app, it) } }
            app.contentResolver.delete(fixture, null, null)
        }
    }

    private fun open(page: String) {
        text(page).performScrollTo().performClick()
        tab("Library").assertDoesNotExist()
    }

    private fun backToRoot() {
        pressBack()
        tab("Library").assertIsDisplayed()
    }

    private fun assertDetailPlayer(rootTop: Dp) {
        tab("Library").assertDoesNotExist()
        val actual = miniPlayer().getUnclippedBoundsInRoot().top - rootTop
        assertEquals(playerTravel.value, actual.value, 1f)
    }

    private val playerTravel = RexyBottomChrome.miniPlayerOffset(true) - RexyBottomChrome.miniPlayerOffset(false)

    private fun awaitText(label: String) {
        compose.waitUntil(15_000) { compose.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty() }
        text(label).assertIsDisplayed()
    }

    private fun miniPlayer(): SemanticsNodeInteraction =
        compose.onNode(hasContentDescription("Play") or hasContentDescription("Pause"))

    private fun listRow(label: String) = compose.onNode(hasText(label) and hasAnyAncestor(hasScrollToIndexAction()))
    private fun text(label: String) = compose.onNodeWithText(label)
    private fun tab(label: String) = compose.onNodeWithContentDescription(label)

    private fun publishSong(): Uri {
        val resolver = app.contentResolver
        val fixture = checkNotNull(resolver.insert(
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
            ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, "rexy-library-navigation-${UUID.randomUUID()}.flac")
                put(MediaStore.MediaColumns.MIME_TYPE, "audio/flac")
                put(MediaStore.MediaColumns.RELATIVE_PATH, "Music/RexyInstrumentation")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
                put(MediaStore.Audio.Media.IS_MUSIC, 1)
            }
        ))
        try {
            instrumentation.context.assets.open("tag-editor/fixture.flac").use { input ->
                checkNotNull(resolver.openOutputStream(fixture)).use { input.copyTo(it) }
            }
            check(resolver.update(fixture, ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }, null, null) == 1)
            return fixture
        } catch (failure: Throwable) {
            resolver.delete(fixture, null, null)
            throw failure
        }
    }

    private companion object {
        const val SONG = "Rexy fixture title"
        const val ARTIST = "Rexy fixture artist"
        const val ALBUM = "Rexy fixture album"
    }
}
