package com.rex.rexy.playback

import android.content.ContentUris
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.test.platform.app.InstrumentationRegistry
import com.rex.rexy.data.local.LocalSongReader
import com.rex.rexy.data.metadata.MetadataCorrectionTest
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.data.local.PlaybackQueueEntry
import com.rex.rexy.data.local.createPreviousDatabase
import com.rex.rexy.data.local.hasMusicReadPermission
import com.rex.rexy.data.local.musicReadPermission
import com.rex.rexy.data.local.openMigratedDatabase
import com.rex.rexy.data.local.stableKey
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackRestorationTest {
    private fun song(id: Long, title: String, album: String = "Album") =
        LocalSong(id, title, "Artist", 60_000L, Uri.parse("content://media/external/audio/media/$id"), album)

    private fun saved(vararg songs: LocalSong, index: Int, position: Long = 12_000L) =
        SavedPlayback(songs.mapIndexed { i, song ->
            PlaybackQueueEntry(i, song.id.toString(), song.uri.toString(), song.title, song.artist,
                song.stableKey, song.mediaVolume)
        }, index, position)

    @Test fun unpluggedQueueVolumeWaitsWithoutDroppingItsTrackOrPosition() {
        val primary = song(1, "Primary").copy(mediaVolume = "external_primary")
        val removable = song(2, "Removable").copy(mediaVolume = "1234-abcd")
        val saved = saved(primary, removable, index = 1)
        val unplugged = PlaybackStorage(setOf("external_primary"), setOf("1234-abcd"))
        val mounted = PlaybackStorage(setOf("external_primary", "1234-abcd"))

        assertEquals(PlaybackLoadResult(null, waitingForStorage = true),
            resolvePlaybackCheckpoint(saved, listOf(primary), { unplugged }) { PlaybackFile.Readable })
        assertEquals(PlaybackLoadResult(null, waitingForStorage = true),
            resolvePlaybackCheckpoint(saved, listOf(primary), { mounted.copy(indexing = true) }) { PlaybackFile.Readable })
        val restored = requireNotNull(
            resolvePlaybackCheckpoint(saved, listOf(primary, removable), { mounted }) { PlaybackFile.Readable }.snapshot
        )
        assertEquals(saved.queue, restored.queue)
        assertEquals(1, restored.currentIndex)
        assertEquals(12_000L, restored.positionMs)
    }

    @Test fun retryableReadAndEmptyScanWaitButDeletedFilesOnMountedStorageAreSkipped() {
        val first = song(1, "First").copy(mediaVolume = "external_primary")
        val second = song(2, "Second").copy(mediaVolume = "external_primary")
        val saved = saved(first, second, index = 0)
        val mounted = PlaybackStorage(setOf("external_primary"), recentVolumes = setOf("unrelated-card"))
        assertEquals(PlaybackLoadResult(null, waitingForStorage = true),
            resolvePlaybackCheckpoint(saved, emptyList(), { mounted }) { error("No tracks to open") })
        assertEquals(PlaybackLoadResult(null, waitingForStorage = true),
            resolvePlaybackCheckpoint(saved, listOf(first, second), { mounted }) {
                if (it == first) PlaybackFile.Unavailable else PlaybackFile.Readable
            })

        for (library in listOf(listOf(first, second), listOf(second))) {
            val restored = requireNotNull(resolvePlaybackCheckpoint(saved, library, { mounted }) {
                if (it == first) PlaybackFile.Missing else PlaybackFile.Readable
            }.snapshot)
            assertEquals(second.stableKey, restored.queue.single().songKey)
            assertEquals(0, restored.currentIndex)
            assertEquals(0L, restored.positionMs)
        }
    }

    @Test fun addingVolumeInformationPreservesTheExistingCheckpoint() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "playback-storage-${UUID.randomUUID()}.db"
        val original = saved(song(7, "Old checkpoint"), index = 0)
        val entry = original.queue.single()
        try {
            createPreviousDatabase(app, name, 17) { db ->
                db.execSQL(
                    "INSERT INTO playback_queue (queueIndex,mediaId,uri,title,artist,songKey) VALUES (0,?,?,?,?,?)",
                    arrayOf(entry.mediaId, entry.uri, entry.title, entry.artist, entry.songKey)
                )
                db.execSQL("INSERT INTO playback_checkpoint (id,currentIndex,positionMs) VALUES (1,0,12000)")
            }
            val db = openMigratedDatabase(app, name)
            try {
                assertEquals(original.queue, db.playback().readQueue())
                assertEquals(12_000L, db.playback().readCheckpoint()?.positionMs)
            } finally {
                db.close()
            }
        } finally {
            app.deleteDatabase(name)
        }
    }

    @Test fun mediaStoreAvailabilityChangeRestoresThePendingQueue() = runBlocking<Unit>(Dispatchers.IO) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val app = instrumentation.targetContext
        if (!app.hasMusicReadPermission()) {
            instrumentation.uiAutomation.grantRuntimePermission(app.packageName, musicReadPermission)
        }
        val original = MetadataCorrectionTest.installFixture(app, "mp3")
        val song = requireNotNull(LocalSongReader.readById(app, ContentUris.parseId(original)))
        app.contentResolver.delete(original, null, null)
        val checkpoint = saved(song.copy(mediaVolume = "disconnected-test-volume"), index = 0, position = 125)
        val service = Intent(app, RexyPlaybackService::class.java)
        PlaybackPersistence.save(app, checkpoint)

        val controller = withContext(Dispatchers.Main) {
            MediaController.Builder(app, SessionToken(app, ComponentName(app, RexyPlaybackService::class.java)))
                .buildAsync()
        }
        var replacement: Uri? = null
        try {
            val player = controller.get(10, TimeUnit.SECONDS)
            val loaded = CompletableDeferred<PlaybackLoadResult>()
            PlaybackPersistence.load(app, storageIndexing = false) { loaded.complete(it) }
            assertEquals(PlaybackLoadResult(null, waitingForStorage = true), withTimeout(10_000) { loaded.await() })
            withContext(Dispatchers.Main) { assertEquals(0, player.mediaItemCount) }

            replacement = MetadataCorrectionTest.installFixture(app, "mp3")
            val replacementId = ContentUris.parseId(replacement).toString()
            withContext(Dispatchers.Main) {
                withTimeout(15_000) {
                    while (player.currentMediaItem?.mediaId != replacementId) delay(50)
                }
                assertEquals(1, player.mediaItemCount)
                assertEquals(125L, player.currentPosition)
                assertEquals(false, player.playWhenReady)
            }
        } finally {
            withContext(Dispatchers.Main) {
                MediaController.releaseFuture(controller)
                app.stopService(service)
            }
            replacement?.let { app.contentResolver.delete(it, null, null) }
            PlaybackPersistence.save(app, SavedPlayback.Empty)
        }
    }

    @Test fun shuffleCoversEachEntryOnceAndVariesAcrossSeeds() {
        val tracks = (0 until 100).toList()
        val orders = (0 until 32).map { seed ->
            val order = shuffledQueue(tracks, kotlin.random.Random(seed))
            assertEquals(tracks, order.sorted())
            assertEquals(tracks.size, order.toSet().size)
            order
        }
        assertEquals(true, orders.distinct().size > 1)
        assertEquals(emptyList<Int>(), shuffledQueue(emptyList<Int>()))
        assertEquals(listOf(1), shuffledQueue(listOf(1)))
        assertEquals(listOf(1, 1, 2), shuffledQueue(listOf(1, 2, 1)).sorted())
    }

    @Test fun restoredShuffleKeepsOrderCurrentTrackAndPosition() {
        val library = (1L..30L).map { song(it, "Song $it") }
        val order = shuffledQueue(library, kotlin.random.Random(17))
        val snapshot = saved(*order.toTypedArray(), index = 12)
        val restored = resolvePlaybackQueue(snapshot, library) { true }
        assertEquals(order.map { it.uri.toString() }, restored.queue.map { it.uri })
        assertEquals(12, restored.currentIndex)
        assertEquals(12_000L, restored.positionMs)
    }

    @Test fun resolvesMovedCurrentAndKeepsItsPositionAfterEarlierEntryDisappears() {
        val deleted = song(1, "Missing")
        val old = song(2, "Moved")
        val moved = song(10, old.title)
        val remaining = song(3, "Remaining")
        val restored = resolvePlaybackQueue(saved(deleted, old, remaining, index = 1),
            listOf(moved, remaining)) { true }

        assertEquals(listOf(moved.uri.toString(), remaining.uri.toString()), restored.queue.map { it.uri })
        assertEquals(listOf(0, 1), restored.queue.map { it.queueIndex })
        assertEquals(moved.stableKey, restored.listeningSongs.getValue(0).songKey)
        assertEquals(0, restored.currentIndex)
        assertEquals(12_000L, restored.positionMs)
    }

    @Test fun unavailableCurrentSelectsNextOrPreviousWithoutInheritingPosition() {
        val first = song(1, "First")
        val blocked = song(2, "Blocked")
        val last = song(3, "Last")
        val library = listOf(first, blocked, last)
        val restored = resolvePlaybackQueue(saved(first, blocked, last, index = 1), library) { it != blocked }
        assertEquals(1, restored.currentIndex)
        assertEquals(last.stableKey, restored.queue[restored.currentIndex].songKey)
        assertEquals(0L, restored.positionMs)
        val tail = resolvePlaybackQueue(saved(first, blocked, index = 1), library) { it != blocked }
        assertEquals(first.stableKey, tail.queue[tail.currentIndex].songKey)
        assertEquals(0L, tail.positionMs)
    }

    @Test fun rejectsRecycledUriAndAmbiguousPortableMatch() {
        val old = song(1, "Title")
        val differentAlbum = song(1, "Title", "Different edition")
        val firstCopy = song(2, "Title")
        val secondCopy = song(3, "Title")
        val restored = resolvePlaybackQueue(saved(old, index = 0),
            listOf(differentAlbum, firstCopy, secondCopy)) { true }
        assertEquals(SavedPlayback.Empty, restored)
    }

    @Test fun playbackServiceSkipsMissingFileAndKeepsPlayableQueue() = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val media = withContext(Dispatchers.IO) { MetadataCorrectionTest.installFixture(app, "mp3") }
        val controller = withContext(Dispatchers.Main) { RexyPlaybackController(app) }
        try {
            val kept = withContext(Dispatchers.IO) {
                requireNotNull(LocalSongReader.readById(app, ContentUris.parseId(media)))
            }
            val missing = song(99, "Missing").copy(uri = Uri.fromFile(File(app.cacheDir, "${UUID.randomUUID()}.mp3")))
            withContext(Dispatchers.Main) { controller.playCollection(listOf(missing, kept)) }
            val recovered = withTimeout(15_000) {
                controller.state.first { it.song?.uri == kept.uri && it.queue.size == 1 && it.durationMs > 0L }
            }
            assertEquals(kept.stableKey, recovered.song?.stableKey)
            assertEquals(kept.uri, recovered.queue.single().song?.uri)
        } finally {
            withContext(Dispatchers.Main) {
                if (controller.state.value.isPlaying) controller.togglePlayback()
                controller.release()
                app.stopService(Intent(app, RexyPlaybackService::class.java))
            }
            withContext(Dispatchers.IO) { app.contentResolver.delete(media, null, null) }
        }
    }

    @Test fun controllerReconnectsWhenItsMediaSessionDisconnects() = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation().targetContext

        fun session(track: LocalSong): MediaSession {
            val player = ExoPlayer.Builder(app).build()
            player.setMediaItem(MediaItem.Builder()
                .setMediaId(track.id.toString())
                .setUri(track.uri)
                .setMediaMetadata(MediaMetadata.Builder().setTitle(track.title).setArtist(track.artist).build())
                .build())
            return MediaSession.Builder(app, player).setId(UUID.randomUUID().toString()).build()
        }

        val original = song(1, "Original session")
        val replacement = song(2, "Replacement session")
        val first = withContext(Dispatchers.Main) { session(original) }
        val second = withContext(Dispatchers.Main) { session(replacement) }
        val target = AtomicReference(first.token)
        val controller = withContext(Dispatchers.Main) { RexyPlaybackController(app, target::get) }
        val firstPlayer = withContext(Dispatchers.Main) { first.player }
        var firstReleased = false
        try {
            withTimeout(10_000) { controller.state.first { it.song?.title == original.title } }
            withContext(Dispatchers.Main) {
                target.set(second.token)
                first.release()
                firstPlayer.release()
                firstReleased = true
            }
            val reconnected = withTimeout(10_000) {
                controller.state.first { it.song?.title == replacement.title }
            }
            assertEquals(replacement.title, reconnected.queue.single().title)
            assertEquals(0, reconnected.currentIndex)
        } finally {
            withContext(Dispatchers.Main) {
                controller.release()
                if (!firstReleased) {
                    first.release()
                    firstPlayer.release()
                }
                val secondPlayer = second.player
                second.release()
                secondPlayer.release()
            }
        }
    }

    @Test fun upgradesLegacyEntryOnlyWhenOriginalUriStillHasMatchingTags() {
        val original = song(1, "Title")
        val legacy = saved(original, index = 0).let {
            it.copy(queue = it.queue.map { entry -> entry.copy(songKey = null) })
        }
        val restored = resolvePlaybackQueue(legacy, listOf(original)) { true }
        assertEquals(original.stableKey, restored.queue.single().songKey)
        assertEquals(legacy.positionMs, restored.positionMs)
        assertEquals(SavedPlayback.Empty, resolvePlaybackQueue(legacy, listOf(song(2, "Title"))) { true })
    }
}
