package com.rex.rexy.feature.home

import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.data.local.PlayEvent
import com.rex.rexy.data.local.PlayEventDao
import com.rex.rexy.data.local.RexyDatabase
import com.rex.rexy.data.local.observeMostPlayed
import com.rex.rexy.data.local.stableKey
import com.rex.rexy.playback.RexyPlaybackController
import com.rex.rexy.ui.theme.RexyTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class MostPlayedTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun queryRanksMeaningfulRecentPlaysAndResolvesAgainstChangingLibrary() = runBlocking<Unit> {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, RexyDatabase::class.java).build()
        try {
            val now = System.currentTimeMillis()
            val songA = song(1L, "Long Track")
            val songB = song(2L, "Short Track", duration = 30_000L)
            val missing = song(3L, "Deleted Track")
            val songC = song(4L, "Another Track")
            val library = MutableStateFlow(listOf(songA.copy(id = 21L, uri = Uri.parse("content://media/audio/21")), songB, songC))
            val dao = db.playEvents()

            withContext(Dispatchers.IO) {
                dao.record(songA, now - 4_000L, 30_000L)
                dao.record(songA, now - 3_000L, 30_000L)
                dao.record(songB, now - 2_000L, 15_000L)
                dao.record(songB, now - 1_000L, 14_999L)
                dao.record(songB, now - TimeUnit.DAYS.toMillis(31), 25_000L)
                dao.record(songC, now - 2_500L, 30_000L)
                dao.record(missing, now - 1_000L, 60_000L)
                dao.record(missing, now + TimeUnit.DAYS.toMillis(1), 60_000L)
            }

            val ranked = observeMostPlayed(library) { dao }.mapNotNull { it.data }
            assertEquals(listOf(21L), withTimeout(5_000) { ranked.first().map { it.id } })

            val subscribed = CompletableDeferred<Unit>()
            val updated = async {
                withTimeout(5_000) {
                    ranked.onEach { subscribed.complete(Unit) }.first { it.firstOrNull()?.id == 2L }
                }
            }
            withTimeout(5_000) { subscribed.await() }
            withContext(Dispatchers.IO) { dao.record(songB, now - 500L, 15_000L) }
            assertEquals(listOf(2L, 21L), updated.await().map { it.id })

            library.value = listOf(songC)
            assertEquals(emptyList<LocalSong>(), withTimeout(5_000) { ranked.first() })

            val expiring = song(5L, "About to expire")
            library.value = listOf(expiring)
            withContext(Dispatchers.IO) {
                dao.record(expiring, System.currentTimeMillis() - TimeUnit.DAYS.toMillis(30) + 2_000L, 30_000L)
                dao.record(expiring, System.currentTimeMillis() - 1_000L, 30_000L)
            }
            var sawExpiringSong = false
            withTimeout(6_000) {
                ranked.onEach { if (it == listOf(expiring)) sawExpiringSong = true }
                    .first { sawExpiringSong && it.isEmpty() }
            }
        } finally {
            db.close()
        }
    }

    @Test
    fun emptySectionStaysHiddenAndCompactGridForwardsSongAndHeaderActions() {
        val songs = mutableStateOf(emptyList<LocalSong>())
        val dark = mutableStateOf(false)
        val width = mutableStateOf(270.dp)
        val longTitle = "A very long title that should fit gracefully in one column"
        val first = song(1L, longTitle)
        var selected: LocalSong? = null
        var opened = false
        compose.setContent {
            RexyTheme(darkTheme = dark.value) {
                Box(Modifier.width(width.value)) {
                    MostPlayedSection(songs.value, onOpen = { opened = true }, onSongSelected = { selected = it })
                }
            }
        }
        compose.onNodeWithText("Most Played").assertDoesNotExist()
        compose.runOnIdle { songs.value = listOf(first, song(2L, "Second"), song(3L, "Third")) }
        compose.onNodeWithText(longTitle).assertIsDisplayed().performClick()
        compose.onNodeWithText("Second").assertIsDisplayed()
        compose.onNodeWithText("Third").assertIsDisplayed()
        compose.onNodeWithText("Most Played").performClick()
        compose.runOnIdle {
            assertEquals(first, selected)
            assertEquals(true, opened)
            dark.value = true
            width.value = 340.dp
        }
        compose.onNodeWithText("Last 30 days").assertIsDisplayed()
    }

    @Test
    fun secondGridSongStartsThroughExistingPlaybackController() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val clip = File.createTempFile("most-played-", ".wav", context.cacheDir)
        val secondClip = File.createTempFile("most-played-", ".wav", context.cacheDir)
        val trackLength = 8_000L
        val sampleRate = 8_000
        val sampleBytes = sampleRate * 8 * 2
        try {
            clip.outputStream().use { out ->
                val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
                    .put("RIFF".toByteArray()).putInt(36 + sampleBytes)
                    .put("WAVEfmt ".toByteArray()).putInt(16)
                    .putShort(1).putShort(1).putInt(sampleRate).putInt(sampleRate * 2)
                    .putShort(2).putShort(16)
                    .put("data".toByteArray()).putInt(sampleBytes)
                out.write(header.array())
                out.write(ByteArray(sampleBytes))
            }
            clip.copyTo(secondClip, overwrite = true)
            // Repeated runs may restore a checkpoint from a previous fixture.
            val firstId = System.currentTimeMillis()
            val first = song(firstId, "First recording", trackLength).copy(uri = Uri.fromFile(clip))
            val second = song(firstId + 1L, "Second recording", trackLength).copy(uri = Uri.fromFile(secondClip))
            val queue = listOf(first, second)
            lateinit var controller: RexyPlaybackController
            compose.runOnIdle {
                controller = RexyPlaybackController(context.applicationContext)
                controller.setUiVisible(true)
            }
            try {
                compose.setContent {
                    RexyTheme {
                        MostPlayedSection(queue, onOpen = {}, onSongSelected = { controller.playOrPause(it, queue) })
                    }
                }
                compose.onNodeWithText(second.title).performClick()
                compose.waitUntil(timeoutMillis = 15_000) {
                    val state = controller.state.value
                    state.song?.id == second.id && state.isPlaying && state.positionMs > 0L
                }
            } finally {
                compose.runOnIdle {
                    if (controller.state.value.isPlaying) controller.togglePlayback()
                    controller.release()
                }
            }
        } finally {
            clip.delete()
            secondClip.delete()
        }
    }

    private fun song(id: Long, title: String, duration: Long = 120_000L) = LocalSong(
        id = id, title = title, artist = "Artist", album = "Album",
        durationMs = duration, uri = Uri.parse("content://media/audio/$id")
    )

    private fun PlayEventDao.record(song: LocalSong, start: Long, listened: Long) {
        insert(PlayEvent(
            songKey = song.stableKey, title = song.title, artist = song.artist, album = song.album,
            durationMs = song.durationMs, startedAtMs = start, listenedMs = listened, completed = false
        ))
    }
}
