package com.rex.rexy.data.metadata

import android.net.Uri
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.data.local.LocalSongReader
import com.rex.rexy.data.local.RexyDatabase
import com.rex.rexy.data.local.stableKey
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MusicMetadataTest {
    @Test
    fun genericAlbumGetsVerifiedMetadataWithoutChangingIdentity() = runBlocking {
        checkLibraryMatch(faded)
    }

    @Test
    fun rejectsConflictingRecordingsAndWrongArtists() = runBlocking {
        val query = requireNotNull(MetadataQuery.from(faded))
        val original = recording(faded.title, faded.artist, 213_000)
        val nearDuplicate = recording(faded.title, faded.artist, 212_000, "00000000-0000-0000-0000-000000000004")
        val cover = recording(faded.title, "Different artist", 212_520, "00000000-0000-0000-0000-000000000005")
        assertNull(MusicBrainzClient { payload(original, nearDuplicate) }.identify(query))
        assertNull(MusicBrainzClient { payload(cover) }.identify(query))
        assertNotNull(MusicBrainzClient { payload(cover, original) }.identify(query))
    }

    @Test
    fun cancellationStopsTheActiveLookupWithoutCachingIt() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = Room.inMemoryDatabaseBuilder(context, RexyDatabase::class.java).build()
        try {
            val starts = AtomicInteger()
            val entered = CompletableDeferred<Unit>()
            val repository = MusicMetadataRepository(database.musicMetadata(), identify = {
                starts.incrementAndGet()
                entered.complete(Unit)
                awaitCancellation()
            })
            val worker = launch { repository.enrich(listOf(faded, faded.copy(title = "Other song"))) }
            entered.await()
            worker.cancelAndJoin()
            assertEquals(1, starts.get())
            assertTrue(database.musicMetadata().statuses().isEmpty())
        } finally {
            database.close()
        }
    }

    @Test
    fun verifiesInstalledLibraryTagsAgainstMockResponses() = runBlocking(Dispatchers.IO) {
        assumeTrue(InstrumentationRegistry.getArguments().getString("rexyMetadataDevice") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val library = LocalSongReader.read(context)
        val actual = library.single { it.title.equals("Faded", true) && it.artist.equals("Alan Walker", true) }
        assertFalse(usefulAlbum(actual.album))
        checkLibraryMatch(actual)

        val another = library.single { it.title.equals("Perfect", true) && it.artist.equals("Ed Sheeran", true) }
        val original = recording(another.title, another.artist, another.durationMs)
        val nearDuplicate = recording(another.title, another.artist, another.durationMs + 500,
            "00000000-0000-0000-0000-000000000005")
        assertNull(MusicBrainzClient { payload(original, nearDuplicate) }.identify(requireNotNull(MetadataQuery.from(another))))

        // Opening through Room validates the additive migration on the installed database.
        RexyDatabase.create(context).musicMetadata().statuses()
        Unit
    }

    @Test
    fun publicEndpointReachableFromDevice() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("rexyMusicBrainzProbe") == "true")
        assumeTrue(MusicBrainzHttp.configured)
        val result = MusicBrainzClient().search(MetadataQuery("We Will Rock You", "Queen", 120_000, null))
        assertTrue(result.recordings.isNotEmpty())
    }

    private suspend fun checkLibraryMatch(song: LocalSong) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = Room.inMemoryDatabaseBuilder(context, RexyDatabase::class.java).build()
        try {
            val calls = AtomicInteger()
            val client = MusicBrainzClient { url ->
                calls.incrementAndGet()
                val query = Uri.parse(url.toString()).getQueryParameter("query").orEmpty()
                assertTrue(query.contains("recording:\"${song.title}\""))
                assertTrue(query.contains("artist:\"${song.artist}\""))
                assertFalse(query.contains("release:"))
                payload(recording(song.title, song.artist, song.durationMs + 400))
            }
            val repository = MusicMetadataRepository(database.musicMetadata(), client::identify)
            val duplicate = song.copy(id = song.id + 10_000)
            repository.enrich(listOf(song, duplicate))
            repository.enrich(listOf(song))
            assertEquals(1, calls.get())
            val enriched = repository.observeLibrary(flowOf(listOf(song))).first()!!.single()
            assertEquals(song.stableKey, enriched.stableKey)
            assertEquals(song.uri, enriched.uri)
            assertEquals(song.album, enriched.album)
            assertEquals("Different World", enriched.displayAlbum)
            assertEquals(2018, enriched.enrichedMetadata?.releaseYear)
            assertEquals(listOf(artistId), enriched.enrichedMetadata?.artistIds)
        } finally {
            database.close()
        }
    }

    @Test fun ambiguousManualSearchStillOffersChoicesWithAutomaticLookupOff() = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(app, RexyDatabase::class.java).build()
        try {
            var requests = 0
            val client = MusicBrainzClient {
                requests++
                payload(recording("Edited", "Singer", 212500),
                    recording("Edited", "Singer", 213000, "00000000-0000-0000-0000-000000000004"))
            }
            val repository = MusicMetadataRepository(db.musicMetadata(), client::identify, client = client)
            val song = repository.observeLibrary(flowOf(listOf(faded))).first()!!.single()
            repository.enrichWhenEnabled(listOf(song), flowOf(false))
            assertEquals(0, requests)
            val query = MetadataQuery("Edited", "Singer", song.durationMs, null)
            val choices = repository.candidates(query)
            assertEquals(1, requests)
            assertEquals(2, choices.size)
            assertNull(matchMusicBrainz(query, choices))
            val selected = choices.last().toMetadata(null)
            assertEquals("Different World", selected.album)
            assertNull(song.enrichedMetadata)
            assertEquals(1, requests)
        } finally { db.close() }
    }

    private fun payload(vararg records: JSONObject): String =
        JSONObject().put("count", records.size).put("recordings", JSONArray(records.toList())).toString()

    private fun recording(title: String, artist: String, duration: Long, id: String = recordingId) =
        JSONObject().put("id", id).put("title", title).put("length", duration)
            .put("first-release-date", "2015")
            .put("artist-credit", JSONArray().put(JSONObject().put("name", artist)
                .put("artist", JSONObject().put("id", artistId))))
            .put("releases", JSONArray().put(JSONObject()
                .put("id", "00000000-0000-0000-0000-000000000007")
                .put("title", "Different World").put("status", "Official").put("date", "2018-12-14")
                .put("release-group", JSONObject().put("id", "00000000-0000-0000-0000-000000000008")
                    .put("primary-type", "Album").put("secondary-types", JSONArray()))))

    private companion object {
        const val recordingId = "00000000-0000-0000-0000-000000000001"
        const val artistId = "00000000-0000-0000-0000-000000000002"
        val faded get() = LocalSong(1L, "Faded", "Alan Walker", 212_520L, Uri.parse("content://media/test/1"), "Music")
    }
}
