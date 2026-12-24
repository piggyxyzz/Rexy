package com.rex.rexy.feature.home

import android.content.ContentUris
import android.content.ContentValues
import android.net.Uri
import android.provider.MediaStore
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.espresso.Espresso.pressBack
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.rex.rexy.data.local.LocalSongReader
import com.rex.rexy.data.local.PlaylistStore
import com.rex.rexy.data.local.musicReadPermission
import com.rex.rexy.data.settings.Appearance
import com.rex.rexy.data.settings.RexySettings
import com.rex.rexy.feature.library.LibraryRoute
import com.rex.rexy.feature.onboarding.OnboardingStage
import com.rex.rexy.feature.onboarding.OnboardingState
import com.rex.rexy.ui.app.RexyApp
import com.rex.rexy.ui.theme.RexyTheme
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@SdkSuppress(minSdkVersion = 29)
class HomeShortcutNavigationTest {
    @get:Rule val compose = createComposeRule()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext
    private val prefs = app.getSharedPreferences("home_shortcuts", 0)

    @Test fun libraryShortcutsInLight() = checkShortcuts(Appearance.Light, collections = false)

    @Test fun collectionShortcutsInDark() = checkShortcuts(Appearance.Dark, collections = true)

    private fun checkShortcuts(appearance: Appearance, collections: Boolean) {
        instrumentation.uiAutomation.grantRuntimePermission(app.packageName, musicReadPermission)
        OnboardingState.save(app, OnboardingStage.Complete)
        RexySettings.setAutoFetchLyrics(app, false)
        val fixture = publishSong()
        val playlist = if (collections) runBlocking { PlaylistStore.create(app, PLAYLIST) } else null
        val savedPins = prefs.getString("pins", null)
        try {
            val routes = if (playlist != null) {
                val song = checkNotNull(LocalSongReader.readById(app, ContentUris.parseId(fixture)))
                listOf(
                    LibraryRoute("history") to "History",
                    LibraryRoute("local") to "Songs",
                    LibraryRoute("playlistTracks", playlist) to PLAYLIST,
                    LibraryRoute("albumTracks", song.displayAlbumKey) to song.displayAlbum,
                    LibraryRoute("artistTracks", song.displayArtist) to song.displayArtist
                )
            } else listOf(
                LibraryRoute("favorites") to "Favorites",
                LibraryRoute("playlists") to "Playlists",
                LibraryRoute("albums") to "Albums",
                LibraryRoute("artists") to "Artists"
            )
            val orderedRoutes = listOf(LibraryRoute("added") to "Recently Added") + routes
            check(prefs.edit().putString("pins", JSONArray(orderedRoutes.map { it.first.stateKey }).toString()).commit())
            val dark = appearance == Appearance.Dark
            compose.setContent {
                RexyTheme(darkTheme = dark) {
                    RexyApp(false, dark, appearance, onAppearanceChange = {})
                }
            }
            compose.waitUntil(20_000) {
                compose.onAllNodes(hasText("Made for you")).fetchSemanticsNodes().isNotEmpty()
            }
            val homeList = compose.onNode(
                hasScrollToIndexAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)
            )
            var reference: List<Float>? = null
            for ((route, title) in orderedRoutes) {
                val label = if (route.page == "local") "Local Music" else title
                val card = compose.onNode(pin(label))
                homeList.performScrollToNode(pin(label))
                val homeTop = card.getUnclippedBoundsInRoot().top.value

                val motion = sampleMotion(label, title)
                val expected = reference
                if (expected == null) reference = motion
                else motion.zip(expected).forEach { (actual, baseline) ->
                    assertEquals("$label motion", baseline, actual, 2f)
                }
                assertEquals("$label scroll restoration", homeTop, card.getUnclippedBoundsInRoot().top.value, 1f)

                repeat(2) {
                    card.performClick()
                    heading(title).assertIsDisplayed()
                    pressBack()
                    assertEquals(homeTop, card.getUnclippedBoundsInRoot().top.value, 1f)
                }
            }
            val (route, title) = routes.last()
            val label = if (route.page == "local") "Local Music" else title
            val card = compose.onNode(pin(label))
            compose.mainClock.autoAdvance = false
            try {
                card.performClick()
                compose.mainClock.advanceTimeBy(80)
                compose.onNodeWithContentDescription("Back").performClick()
                compose.mainClock.advanceTimeBy(80)
                card.performSemanticsAction(SemanticsActions.OnClick)
            } finally {
                compose.mainClock.autoAdvance = true
            }
            heading(title).assertIsDisplayed()
            pressBack()
            card.assertIsDisplayed()
        } finally {
            prefs.edit().putString("pins", savedPins).commit()
            if (playlist != null) runBlocking { PlaylistStore.delete(app, playlist) }
            app.contentResolver.delete(fixture, null, null)
        }
    }

    private fun sampleMotion(label: String, title: String): List<Float> {
        val card = compose.onNode(pin(label))
        val homeLeft = card.getUnclippedBoundsInRoot().left.value
        val incoming = heading(title)
        val back = compose.onNodeWithContentDescription("Back")
        compose.mainClock.autoAdvance = false
        try {
            card.performClick()
            compose.mainClock.advanceTimeBy(80)
            val first = incoming.getUnclippedBoundsInRoot().left.value
            compose.mainClock.advanceTimeBy(80)
            val second = incoming.getUnclippedBoundsInRoot().left.value
            compose.mainClock.advanceTimeBy(240)
            val settled = incoming.getUnclippedBoundsInRoot().left.value
            assertTrue("$label opens from the right", first > second && second > settled)

            back.performClick()
            compose.mainClock.advanceTimeBy(80)
            val returnFirst = card.getUnclippedBoundsInRoot().left.value
            compose.mainClock.advanceTimeBy(80)
            val returnSecond = card.getUnclippedBoundsInRoot().left.value
            compose.mainClock.advanceTimeBy(240)
            assertTrue("$label returns from the left", returnFirst < returnSecond && returnSecond < homeLeft)
            return listOf(first - settled, second - settled, returnFirst - homeLeft, returnSecond - homeLeft)
        } finally {
            compose.mainClock.autoAdvance = true
        }
    }

    private fun pin(label: String) =
        hasText(label) and hasClickAction() and !(hasText("Album") or hasText("Playlist"))

    private fun heading(title: String) = compose.onNode(
        hasText(title) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)
    )

    private fun publishSong(): Uri {
        val resolver = app.contentResolver
        val uri = checkNotNull(resolver.insert(
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
            ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, "rexy-home-navigation-${UUID.randomUUID()}.flac")
                put(MediaStore.MediaColumns.MIME_TYPE, "audio/flac")
                put(MediaStore.MediaColumns.RELATIVE_PATH, "Music/RexyInstrumentation")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
                put(MediaStore.Audio.Media.IS_MUSIC, 1)
            }
        ))
        try {
            instrumentation.context.assets.open("tag-editor/fixture.flac").use { input ->
                checkNotNull(resolver.openOutputStream(uri)).use { input.copyTo(it) }
            }
            check(resolver.update(uri, ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }, null, null) == 1)
            return uri
        } catch (failure: Throwable) {
            resolver.delete(uri, null, null)
            throw failure
        }
    }

    private companion object {
        const val PLAYLIST = "Home shortcut fixture playlist"
    }
}
