package com.rex.rexy.playback

import android.content.Intent
import android.net.Uri
import androidx.test.platform.app.InstrumentationRegistry
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.data.local.RexyDatabase
import com.rex.rexy.data.local.stableKey
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LargeQueueStartupTest {
    @Test fun largeQueueKeepsSelectionOrderAndPersistenceAndCanBeSuperseded() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val app = instrumentation.targetContext
        val files = List(2) { File.createTempFile("large-queue", ".mp3", app.cacheDir) }
        withContext(Dispatchers.IO) {
            val audio = instrumentation.context.assets.open("artwork/without-cover.mp3").use { it.readBytes() }
            val tagEnd = 10 + (6..9).fold(0) { acc, i -> (acc shl 7) or (audio[i].toInt() and 127) }
            val offset = tagEnd + 182
            for (file in files) {
                file.outputStream().buffered().use { out ->
                    repeat(120) { out.write(audio, offset, audio.size - offset) }
                }
            }
        }
        val queue = List(1_000) { index ->
            LocalSong(index.toLong(), "Track $index", "Artist", 45_000L,
                Uri.fromFile(files[if (index == 997) 1 else 0]), "Album")
        }
        val selected = queue[997]
        val player = withContext(Dispatchers.Main) { RexyPlaybackController(app) }
        try {
            withContext(Dispatchers.Main) { player.playCollectionTrack("selected", selected, queue) }
            val playing = withTimeout(20_000) {
                player.state.first { it.queue.size == queue.size && it.isPlaying && it.currentIndex == 997 }
            }
            assertEquals(selected.stableKey, playing.song?.stableKey)
            assertEquals(queue.map(LocalSong::id), playing.queue.map { it.song?.id })
            withContext(Dispatchers.IO) {
                val dao = RexyDatabase.create(app).playback()
                withTimeout(20_000) {
                    while (dao.readQueue().size != queue.size) delay(50)
                }
                assertEquals(queue.map(LocalSong::stableKey), dao.readQueue().map { it.songKey })
                assertEquals(997, dao.readCheckpoint()?.currentIndex)
            }

            assertTrue(withContext(Dispatchers.Main) { player.moveQueueTrack(997, 998) })
            val reordered = checkNotNull(withTimeoutOrNull(10_000) {
                player.state.first { it.currentIndex == 998 && it.queue.getOrNull(998)?.song?.id == selected.id }
            }) {
                val state = player.state.value
                "Reorder did not publish index 998. Current index=${state.currentIndex}, current id=${state.song?.id}, " +
                    "queue near move=${state.queue.drop(996).take(4).map { it.song?.id }}"
            }
            assertEquals(selected.stableKey, reordered.song?.stableKey)
            withContext(Dispatchers.IO) {
                val dao = RexyDatabase.create(app).playback()
                val persisted = withTimeoutOrNull(10_000) {
                    while (dao.readQueue().getOrNull(998)?.songKey != selected.stableKey) delay(50)
                    true
                }
                check(persisted == true) {
                    "Reorder did not persist index 998. Rows near move: ${dao.readQueue().drop(996).take(4).map { it.mediaId }}"
                }
                assertEquals(998, dao.readCheckpoint()?.currentIndex)
            }

            withContext(Dispatchers.Main) { player.shuffleCollection("shuffled", queue) }
            val shuffled = withTimeout(20_000) {
                player.state.first { it.queue.size == queue.size && it.collectionId == "shuffled" && it.isPlaying }
            }
            val shuffledIds = shuffled.queue.map { it.song?.id }
            assertEquals(queue.map(LocalSong::id), shuffledIds.filterNotNull().sorted())
            assertNotEquals(queue.map(LocalSong::id), shuffledIds)
            assertEquals(shuffled.queue.first().song?.id, shuffled.song?.id)

            withContext(Dispatchers.Main) {
                player.shuffleCollection("superseded", queue)
                player.playCollection(listOf(selected))
            }
            withTimeout(15_000) {
                player.state.first { it.queue.size == 1 && it.song?.id == selected.id }
            }
            delay(500)
            assertEquals(listOf(selected.stableKey), player.state.value.queue.map { it.song?.stableKey })
            withContext(Dispatchers.IO) {
                val dao = RexyDatabase.create(app).playback()
                withTimeout(15_000) {
                    while (dao.readQueue().map { it.songKey } != listOf(selected.stableKey)) delay(50)
                }
                assertEquals(0, dao.readCheckpoint()?.currentIndex)
            }
        } finally {
            withContext(Dispatchers.Main) {
                if (player.state.value.isPlaying) player.togglePlayback()
                player.release()
                app.stopService(Intent(app, RexyPlaybackService::class.java))
            }
            PlaybackPersistence.save(app, SavedPlayback.Empty)
            files.forEach(File::delete)
        }
    }
}
