package com.rex.rexy.playback

import android.content.ContentUris
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.data.local.LocalSongReader
import com.rex.rexy.data.local.RexyDatabase
import com.rex.rexy.data.local.SongMemory
import com.rex.rexy.data.local.SongMemoryStore
import com.rex.rexy.data.local.hasMusicReadPermission
import com.rex.rexy.data.local.musicReadPermission
import com.rex.rexy.data.local.stableKey
import com.rex.rexy.feature.discover.MemoryCollection
import com.rex.rexy.feature.discover.MemoryCollectionKind
import com.rex.rexy.feature.discover.memoryCollections
import java.time.ZonedDateTime
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class MemoryRadioCollectionsPlaybackTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext
    private val db = RexyDatabase.create(app)
    private val catalog = MemoryRadioCatalog.get(app)
    private val fixtures = mutableListOf<Uri>()
    private val memories = mutableListOf<SongMemory>()
    private var playback: RexyPlaybackController? = null

    @Before fun grantMusicAccess() {
        check(app.packageName == "com.rex.rexy.instrumented")
        if (!app.hasMusicReadPermission()) instrumentation.uiAutomation.grantRuntimePermission(app.packageName, musicReadPermission)
    }

    @After fun cleanup() = runBlocking {
        check(app.packageName == "com.rex.rexy.instrumented")
        QueueStartupProfile.enabled = false
        withContext(Dispatchers.Main) {
            playback?.exitMemoryRadio()
            RexyPlaybackService.connectPlayer?.apply {
                clearMediaItems()
                stop()
            }
            playback?.release()
            app.stopService(Intent(app, RexyPlaybackService::class.java))
        }
        try {
            awaitPlayer { RexyPlaybackService.instance == null }
        } finally {
            withContext(Dispatchers.IO) {
                memories.forEach { db.memories().delete(it.id, it.songKey) }
                fixtures.forEach { app.contentResolver.delete(it, null, null) }
            }
        }
    }

    @Test fun switchingAndRapidSelectionKeepTheOriginalQueueAndNotesPrivate() = runBlocking {
        val ordinary = fixture()
        val first = fixture()
        val second = fixture()
        val firstMoment = save(first, "private first")
        val secondMoment = save(second, "private second")
        val sameSong = save(first, "private same song")
        val controller = controller()
        withContext(Dispatchers.Main) { controller.playCollection(listOf(ordinary)) }
        awaitPlayer { RexyPlaybackService.connectPlayer?.isPlaying == true && controller.state.value.durationMs > 0 }
        withContext(Dispatchers.Main) {
            controller.togglePlayback()
            controller.seekTo(4321)
        }
        awaitPlayer { controller.state.value.positionMs == 4321L }
        withContext(Dispatchers.Main) {
            controller.toggleMemoryCollection("test:older", listOf(firstMoment.id, secondMoment.id, sameSong.id))
        }
        awaitPlayer { controller.state.value.memorySegment?.memoryId == firstMoment.id && controller.state.value.isPlaying }
        assertEquals("test:older", controller.state.value.collectionId)
        assertEquals("private first", controller.state.value.memorySegment?.note)
        assertEquals(listOf(firstMoment.id, secondMoment.id, sameSong.id), controller.state.value.queue.map { it.entryId })

        val inserted = save(second, "private added later")
        awaitCatalog { data -> data.moments.any { it.memory.id == inserted.id } }
        assertEquals(3, controller.state.value.queue.size)

        withContext(Dispatchers.Main) { controller.seekTo(14_850) }
        awaitPlayer { controller.state.value.memorySegment?.memoryId == secondMoment.id }
        assertEquals(second.uri, controller.state.value.song?.uri)
        assertEquals("private second", controller.state.value.memorySegment?.note)
        withContext(Dispatchers.Main) {
            val published = requireNotNull(RexyPlaybackService.connectPlayer)
            repeat(published.mediaItemCount) { index ->
                val item = published.getMediaItemAt(index)
                assertNull(item.mediaMetadata.extras)
                assertNull(item.requestMetadata.extras)
                assertFalse(item.mediaId.contains(requireNotNull(item.memorySegment()).memoryId))
                val extras = requireNotNull(item.playbackExtras)
                @Suppress("DEPRECATION")
                val values = extras.keySet().map(extras::get)
                assertFalse(values.any { it.toString().contains("private ") })
            }
            controller.toggleMemoryCollection("test:intermediate", listOf(firstMoment.id))
            controller.toggleMemoryCollection("test:latest", listOf(sameSong.id, inserted.id))
        }
        awaitPlayer { controller.state.value.collectionId == "test:latest" && controller.state.value.isPlaying }
        assertEquals(listOf(sameSong.id, inserted.id), controller.state.value.queue.map { it.entryId })
        assertEquals("private same song", controller.state.value.memorySegment?.note)

        withContext(Dispatchers.Main) { controller.exitMemoryRadio() }
        awaitPlayer { controller.state.value.song?.uri == ordinary.uri && controller.state.value.durationMs > 0 }
        assertEquals(listOf(ordinary.uri), controller.state.value.queue.map { it.song?.uri })
        assertFalse(controller.state.value.isPlaying)
        assertEquals(4321L, controller.state.value.positionMs)
    }

    @Test fun catalogReactsToEditsDeletesAndRestoredRowsAndRadioCanExitToAnEmptyQueue() = runBlocking {
        val updates = MutableStateFlow(MemoryCatalogSnapshot(0, emptyList()))
        val observation = launch { catalog.observe().collect { updates.value = it } }
        suspend fun awaitUpdate(predicate: (MemoryCatalogSnapshot) -> Boolean) =
            withTimeout(20_000) { updates.first(predicate) }
        try {
            verifyCatalogAndEmptyQueue(::awaitUpdate)
        } finally {
            observation.cancel()
        }
    }

    @Test fun contextualRolloverPreservesTheActiveQueueUntilTheNewContextIsSelected() = runBlocking {
        val ordinary = listOf(fixture(), fixture())
        val source = fixture()
        val before = ZonedDateTime.parse("2026-03-17T21:59:59Z")
        val evening = saveAt(source, "evening note", before.minusDays(1))
        val night = saveAt(source, "night note", before.plusSeconds(1).minusDays(1))
        val newNight = saveAt(source, "new night note", before.plusSeconds(1))
        val anniversary = saveAt(source, "anniversary note", before.plusDays(1).minusYears(1).withHour(14))
        val ids = setOf(evening.id, night.id, newNight.id, anniversary.id)
        val catalog = awaitCatalog { it.moments.count { moment -> moment.memory.id in ids } == ids.size }
        val data = MemoryCatalogSnapshot(ids.size, catalog.moments.filter { it.memory.id in ids })
        val controller = controller()
        suspend fun select(collection: MemoryCollection) {
            withContext(Dispatchers.Main) { controller.toggleMemoryCollection(collection.id, collection.memoryIds) }
            awaitPlayer { controller.state.value.collectionId == collection.id && RexyPlaybackService.connectPlayer?.isPlaying == true }
            assertEquals(collection.memoryIds, controller.state.value.queue.map { it.entryId })
        }

        withContext(Dispatchers.Main) { controller.playCollectionTrack(null, ordinary[1], ordinary) }
        awaitPlayer {
            controller.state.value.song?.uri == ordinary[1].uri && controller.state.value.durationMs > 0 &&
                RexyPlaybackService.connectPlayer?.isPlaying == true
        }
        withContext(Dispatchers.Main) {
            controller.togglePlayback()
            controller.seekTo(4321)
        }
        awaitPlayer { controller.state.value.positionMs == 4321L }

        val eveningMix = memoryCollections(data, before).single { it.kind == MemoryCollectionKind.RightNow }
        val nightMix = memoryCollections(data, before.plusSeconds(1)).single { it.kind == MemoryCollectionKind.RightNow }
        val midnight = memoryCollections(data, before.plusHours(3))
        val midnightMix = midnight.single { it.kind == MemoryCollectionKind.RightNow }
        val anniversaryMix = midnight.single { it.kind == MemoryCollectionKind.OnThisDay }
        assertEquals(listOf(evening.id), eveningMix.memoryIds)
        assertEquals(listOf(night.id), nightMix.memoryIds)
        assertEquals(listOf(newNight.id, night.id), midnightMix.memoryIds)
        assertEquals(listOf(anniversary.id), anniversaryMix.memoryIds)
        assertNotEquals(nightMix.id, midnightMix.id)
        assertEquals(ordinary[1].uri, controller.state.value.song?.uri)

        select(eveningMix)
        awaitPlayer { controller.state.value.memorySegment?.note == "evening note" }
        assertEquals(eveningMix.id, controller.state.value.collectionId)
        select(nightMix)
        val refreshed = memoryCollections(data, before.plusHours(3)).single { it.kind == MemoryCollectionKind.RightNow }
        assertEquals(nightMix.id, controller.state.value.collectionId)
        assertEquals(listOf(night.id), controller.state.value.queue.map { it.entryId })
        assertTrue(controller.state.value.isPlaying)
        select(refreshed)
        awaitPlayer { controller.state.value.memorySegment?.note == "new night note" }
        select(anniversaryMix)

        withContext(Dispatchers.Main) { controller.exitMemoryRadio() }
        awaitPlayer {
            controller.state.value.song?.uri == ordinary[1].uri && controller.state.value.durationMs > 0 &&
                controller.state.value.positionMs == 4321L
        }
        assertEquals(ordinary.map { it.uri }, controller.state.value.queue.map { it.song?.uri })
        assertFalse(controller.state.value.isPlaying)
    }

    private suspend fun verifyCatalogAndEmptyQueue(
        awaitUpdate: suspend ((MemoryCatalogSnapshot) -> Boolean) -> MemoryCatalogSnapshot
    ) {
        val song = fixture()
        val memory = save(song, "original")
        awaitUpdate { data -> data.moments.any { it.memory.id == memory.id } }
        SongMemoryStore.edit(app, memory, "edited")
        awaitUpdate { data -> data.moments.any { it.memory.id == memory.id && it.segment.note == "edited" } }
        SongMemoryStore.delete(app, memory)
        awaitUpdate { data -> data.moments.none { it.memory.id == memory.id } }
        // Restore writes through the same Room DAO in a transaction.
        withContext(Dispatchers.IO) {
            db.runInTransaction(Runnable { db.memories().insert(memory) })
        }
        awaitUpdate { data -> data.moments.any { it.memory.id == memory.id && it.segment.note == "original" } }

        val controller = controller()
        withContext(Dispatchers.Main) { controller.playCollection(listOf(song)) }
        awaitPlayer { controller.state.value.song?.uri == song.uri && RexyPlaybackService.connectPlayer?.isPlaying == true }
        withContext(Dispatchers.Main) { requireNotNull(RexyPlaybackService.connectPlayer).clearMediaItems() }
        awaitPlayer { controller.state.value.queue.isEmpty() }
        withContext(Dispatchers.Main) { controller.toggleMemoryCollection("test:empty", listOf(memory.id)) }
        awaitPlayer { controller.state.value.memorySegment?.memoryId == memory.id && controller.state.value.isPlaying }
        withContext(Dispatchers.Main) { controller.exitMemoryRadio() }
        awaitPlayer { controller.state.value.queue.isEmpty() && controller.state.value.song == null }
        assertFalse(controller.state.value.isPlaying)

        app.contentResolver.delete(fixtures.removeAt(fixtures.lastIndex), null, null)
        awaitUpdate { data -> data.savedCount > 0 && data.moments.none { it.memory.id == memory.id } }
        assertTrue(catalog.forPlayback(listOf(memory.id)).isEmpty())
    }

    @Test fun benchmarkSmallAndLargeMemoryLibraries() = runBlocking {
        QueueStartupProfile.enabled = true
        val controller = controller()
        val catalogEntries = mutableListOf<SongMemory>()
        val ordinary = fixture()
        val songs = mutableListOf(ordinary)
        // Give the benchmark a known ordinary queue before timing radio launches.
        withContext(Dispatchers.Main) { controller.playCollection(listOf(ordinary)) }
        awaitPlayer { controller.state.value.song?.uri == ordinary.uri && RexyPlaybackService.connectPlayer?.isPlaying == true }
        withContext(Dispatchers.Main) { controller.togglePlayback() }
        awaitPlayer { !controller.state.value.isPlaying }
        for ((songCount, momentCount) in listOf(3 to 6, 60 to 1200)) {
            repeat(songCount - songs.size) { songs += fixture() }
            val namespace = UUID.randomUUID().toString()
            val now = ZonedDateTime.now()
            val newest = now.toInstant().toEpochMilli()
            val newEntries = List(momentCount) { index ->
                val song = songs[index % songs.size]
                SongMemory("$namespace:$index", song.stableKey, song.title, song.artist, song.album,
                    song.durationMs, "", newest - index, newest - index, 20_000)
            }
            memories += newEntries
            withContext(Dispatchers.IO) {
                db.runInTransaction(Runnable {
                    catalogEntries.forEach { db.memories().delete(it.id, it.songKey) }
                    newEntries.forEach { db.memories().insert(it) }
                })
            }
            catalogEntries.clear()
            catalogEntries += newEntries
            val started = SystemClock.elapsedRealtimeNanos()
            val first = awaitCatalog { data -> data.moments.count { it.memory.id.startsWith(namespace) } == momentCount }
            val local = MemoryCatalogSnapshot(momentCount, first.moments.filter { it.memory.id.startsWith(namespace) })
            val collections = withContext(Dispatchers.Default) { memoryCollections(local, now) }
            val ids = collections.first { it.kind == MemoryCollectionKind.YourMoments }.memoryIds
            val generateMs = (SystemClock.elapsedRealtimeNanos() - started) / 1e6
            val launchMs = List(5) { index ->
                val start = SystemClock.elapsedRealtimeNanos()
                withContext(Dispatchers.Main) { controller.toggleMemoryCollection("bench:$namespace:$index", ids) }
                awaitPlayer {
                    controller.state.value.collectionId == "bench:$namespace:$index" &&
                        RexyPlaybackService.connectPlayer?.isPlaying == true
                }
                (SystemClock.elapsedRealtimeNanos() - start) / 1e6
            }
            val indexed = withContext(Dispatchers.IO) { LocalSongReader.read(app).size }
            Log.i("RexyMemoryBench", "songs=$songCount indexed=$indexed moments=$momentCount generationMs=$generateMs startupMs=$launchMs")
            withContext(Dispatchers.Main) { controller.exitMemoryRadio() }
        }
    }

    private suspend fun controller(): RexyPlaybackController = withContext(Dispatchers.Main) {
        RexyPlaybackController(app).also { playback = it }
    }.also { awaitPlayer { RexyPlaybackService.connectPlayer != null } }

    private suspend fun fixture(): LocalSong = withContext(Dispatchers.IO) {
        val uri = publishSilence(app).also(fixtures::add)
        requireNotNull(LocalSongReader.readById(app, ContentUris.parseId(uri)))
    }

    private suspend fun save(song: LocalSong, note: String): SongMemory =
        SongMemoryStore.add(app, song, note, 30_000).also(memories::add)

    private suspend fun saveAt(song: LocalSong, note: String, time: ZonedDateTime): SongMemory = withContext(Dispatchers.IO) {
        val timestamp = time.toInstant().toEpochMilli()
        val memory = SongMemory(UUID.randomUUID().toString(), song.stableKey, song.title, song.artist, song.album,
            song.durationMs, note, timestamp, timestamp, 30_000)
        check(db.memories().insert(memory) != -1L)
        memory.also(memories::add)
    }

    private suspend fun awaitPlayer(predicate: () -> Boolean) = withContext(Dispatchers.Main) {
        withTimeout(20_000) { while (!predicate()) delay(10) }
    }

    private suspend fun awaitCatalog(predicate: (MemoryCatalogSnapshot) -> Boolean): MemoryCatalogSnapshot =
        withTimeout(20_000) { catalog.observe().first(predicate) }
}
