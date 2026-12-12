package com.rex.rexy.data.artist

import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.ui.components.ArtistPortrait
import com.rex.rexy.ui.theme.RexyTheme
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@RunWith(AndroidJUnit4::class)
class ArtistProfilesTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun portraitCreditsAreAccessibleInLightAndDark() = runBlocking {
        withCache { directory ->
            val repository = ArtistProfileRepository(directory, { true }, FixtureService().client)
            assertNotNull(repository.load(request))
            val dark = mutableStateOf(false)
            val song = LocalSong(1, "Fixture track", request.artist, 1_000, Uri.EMPTY, request.albums.single())
            var opened = false
            compose.setContent {
                RexyTheme(darkTheme = dark.value) {
                    ArtistPortrait(request.artist, listOf(song), 28.dp, Modifier.size(76.dp),
                        onClick = { opened = true }, repository = repository)
                }
            }

            val photo = compose.onNodeWithContentDescription("Fixture artist portrait")
            photo.assertIsDisplayed().performClick()
            compose.runOnIdle { assertTrue(opened) }
            repeat(2) { appearance ->
                compose.runOnIdle { dark.value = appearance == 1 }
                photo.performSemanticsAction(SemanticsActions.OnLongClick)
                compose.onNodeWithText("Fixture photographer").assertIsDisplayed()
                compose.onNodeWithText("CC BY-SA 4.0").assertIsDisplayed()
                compose.onNodeWithText("Wikimedia Commons").assertIsDisplayed()
                compose.onNodeWithText("Done").performClick()
                compose.onNodeWithText("Photo credits").assertDoesNotExist()
            }
        }
    }

    @Test
    fun confirmedPortraitIsSharedAndSurvivesDisablingDownloads() = runBlocking {
        val service = FixtureService()
        withCache { directory ->
            var enabled = true
            val repository = ArtistProfileRepository(directory, { enabled }, service.client)
            val portraits = List(4) { async { repository.load(request) } }.awaitAll()
            val portrait = requireNotNull(portraits.first())
            assertTrue(portraits.all { it === portrait })
            assertEquals(1, service.images.get())
            assertEquals("Q1", portrait.profile.wikidataId)
            assertEquals("Fixture photographer", portrait.profile.portrait.author)
            assertEquals("CC BY-SA 4.0", portrait.profile.portrait.license)
            assertEquals("https://commons.wikimedia.org/wiki/File:Fixture.jpg", portrait.profile.portrait.sourceUrl)
            assertTrue(repository.diskSizeBytes() > 0)
            val before = service.requests.get()
            enabled = false

            RandomAccessFile(directory.listFiles()!!.single(), "rw").use { it.writeInt(1) }
            val reopened = ArtistProfileRepository(directory, { enabled }, service.client)
            assertEquals(portrait.profile, reopened.load(request)?.profile)
            assertNull(reopened.load(request.copy(artist = "Different artist")))
            assertEquals(before, service.requests.get())

            val unrelated = File(directory.parentFile, "${directory.name}-unrelated")
            try {
                unrelated.writeText("album cache fixture")
                reopened.clear()
                assertEquals(0L, reopened.diskSizeBytes())
                assertNull(reopened.load(request))
                assertEquals("album cache fixture", unrelated.readText())
            } finally {
                unrelated.delete()
            }
        }
    }

    @Test
    fun ambiguousMatchUsesFallbackAndRetriesAfterItsCacheExpires() = runBlocking {
        val service = FixtureService(ambiguous = true)
        withCache { directory ->
            var now = 1_000L
            val repository = ArtistProfileRepository(directory, { true }, service.client, now = { now })
            assertNull(repository.load(request))
            val firstAttempt = service.requests.get()
            assertTrue(firstAttempt > 0)
            assertEquals(0, service.images.get())
            service.ambiguous = false
            assertNull(repository.load(request))
            assertEquals(firstAttempt, service.requests.get())

            now += TimeUnit.DAYS.toMillis(8)
            assertNotNull(repository.load(request))
            assertEquals(1, service.images.get())
        }
    }

    @Test
    fun legacyNegativeCacheEntryRetriesWithTheUpdatedThumbnailHost() = runBlocking {
        val service = FixtureService(ambiguous = true)
        withCache { directory ->
            val repository = ArtistProfileRepository(directory, { true }, service.client)
            assertNull(repository.load(request))
            RandomAccessFile(directory.listFiles()!!.single(), "rw").use { it.writeInt(1) }
            service.ambiguous = false

            assertNotNull(repository.load(request))
            assertEquals(1, service.images.get())
        }
    }

    @Test
    fun verifiedMusicBrainzIdentityWorksWithoutAnAlbum() = runBlocking {
        val service = FixtureService()
        withCache { directory ->
            val repository = ArtistProfileRepository(directory, { true }, service.client)
            val verified = request.copy(albums = emptyList(), musicBrainzArtistId = artistMbid)
            assertEquals("Q1", repository.load(verified)?.profile?.wikidataId)
            assertEquals(1, service.images.get())
        }
    }

    private suspend fun withCache(block: suspend (File) -> Unit) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File.createTempFile("artist-profiles-test-", ".cache", context.cacheDir)
        check(directory.delete() && directory.mkdir())
        try {
            block(directory)
        } finally {
            directory.deleteRecursively()
        }
    }

    private class FixtureService(var ambiguous: Boolean = false) {
        val requests = AtomicInteger()
        val images = AtomicInteger()
        val client = WikimediaArtistClient { uri, _, enabled ->
            check(enabled())
            requests.incrementAndGet()
            val url = Uri.parse(uri.toString())
            when {
                uri.host == "thumb.wikimedia.org" -> {
                    images.incrementAndGet()
                    val bitmap = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
                    try {
                        bitmap.eraseColor(Color.MAGENTA)
                        ByteArrayOutputStream().use {
                            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
                            it.toByteArray()
                        }
                    } finally {
                        bitmap.recycle()
                    }
                }
                url.getQueryParameter("srsearch") == "haswbstatement:P434=$artistMbid" ->
                    """{"query":{"search":[{"title":"Q1"}]}}""".encodeToByteArray()
                uri.host == "commons.wikimedia.org" -> """
                    {"query":{"pages":[{"imageinfo":[{
                      "thumburl":"https://thumb.wikimedia.org/wikipedia/commons/thumb/fixture.png",
                      "descriptionurl":"https://commons.wikimedia.org/wiki/File:Fixture.jpg",
                      "thumbmime":"image/png","extmetadata":{
                        "Artist":{"value":"<b>Fixture photographer</b>"},
                        "Credit":{"value":"Own work"},
                        "License":{"value":"cc-by-sa-4.0"},
                        "LicenseShortName":{"value":"CC BY-SA 4.0"},
                        "LicenseUrl":{"value":"https://creativecommons.org/licenses/by-sa/4.0/"}
                      }
                    }]}]}}
                """.trimIndent().encodeToByteArray()
                url.getQueryParameter("action") == "wbsearchentities" -> {
                    val result = if (url.getQueryParameter("search") == "Fixture artist") {
                        """{"id":"Q1","label":"Fixture artist"},{"id":"Q2","label":"Fixture artist"}"""
                    } else """{"id":"Q3","label":"Fixture album"}"""
                    """{"search":[$result]}""".encodeToByteArray()
                }
                else -> {
                    val performer = if (ambiguous) "${claim("""{"id":"Q1"}""")},${claim("""{"id":"Q2"}""")}"
                        else claim("""{"id":"Q1"}""")
                    """
                        {"entities":{
                          "Q1":{"claims":{"P18":[${claim(org.json.JSONObject.quote("Fixture.jpg"))}],
                            "P434":[${claim(org.json.JSONObject.quote(artistMbid))}]}},
                          "Q2":{"claims":{}},
                          "Q3":{"claims":{"P31":[${claim("""{"id":"Q482994"}""")}],"P175":[$performer]}}
                        }}
                    """.trimIndent().encodeToByteArray()
                }
            }
        }

        private fun claim(value: String): String =
            """{"rank":"normal","mainsnak":{"datavalue":{"value":$value}}}"""
    }

    private companion object {
        const val artistMbid = "00000000-0000-0000-0000-000000000002"
        val request = ArtistProfileRequest("Fixture artist", listOf("Fixture album"))
    }
}
