package com.rex.rexy.playback

import android.content.Intent
import android.net.Uri
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ShuffleOrder.DefaultShuffleOrder
import androidx.test.platform.app.InstrumentationRegistry
import com.rex.rexy.data.local.ListeningStart
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.data.local.PlayEventStore
import com.rex.rexy.data.local.RexyDatabase
import com.rex.rexy.data.local.stableKey
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@androidx.annotation.OptIn(UnstableApi::class)
class MissingTrackRecoveryTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var clip: Uri
    private val started = mutableListOf<String>()
    private val failures = mutableListOf<Pair<String, Int>>()

    @Test fun missingFinalTrackDoesNotRestartTheCompletedTrack() = withPlayer { controller ->
        val completed = song(1)
        val unavailable = missing(2)
        playQueue(completed, unavailable)
        assertMissing(2)
        assertEquals("Playback starts including recovery", listOf("1"), started)
        assertFalse(playWhenReady)
        assertEquals(1, mediaItemCount)
        assertEquals("1", currentMediaItem?.mediaId)

        val event = PlayEventStore.snapshot(app) { it.playEvents().readAllForBackup() }
            .single { it.songKey == completed.stableKey || it.songKey == unavailable.stableKey }
        assertEquals(completed.stableKey, event.songKey)
        assertTrue(event.completed)

        withTimeout(10_000) { controller.state.first { it.queue.size == 1 && !it.isPlaying } }
        controller.togglePlayback()
        withTimeout(10_000) { while (!isPlaying) delay(20) }
        assertEquals(listOf("1", "1"), started)
    }

    @Test fun missingTailKeepsTheLastPlayableQueuePositionPaused() = withPlayer {
        playQueue(song(1), song(2), missing(3), missing(4), start = 1)
        assertMissing(3, 4)
        assertEquals(listOf("2"), started)
        assertFalse(playWhenReady)
        assertEquals("2", currentMediaItem?.mediaId)
        assertSavedQueue(song(1), song(2), index = 1)
    }

    @Test fun consecutiveMissingMiddleTracksSkipToTheNextPlayableTrack() = withPlayer {
        playQueue(song(1), missing(2), missing(3), song(4))
        assertMissing(2, 3)
        assertEquals(listOf("1", "4"), started)
        assertEquals(2, mediaItemCount)
        assertEquals(1, currentMediaItemIndex)
        assertSavedQueue(song(1), song(4), index = 1)
    }

    @Test fun shuffleCanAdvanceToALowerQueueIndex() = withPlayer {
        playQueue(song(1), missing(2), song(3), start = 1, shuffle = intArrayOf(1, 0, 2))
        assertMissing(2)
        assertEquals(listOf("1"), started)
        assertTrue(shuffleModeEnabled)
    }

    @Test fun missingFirstTrackSkipsToTheShuffledSuccessorAfterRenumbering() = withPlayer {
        playQueue(missing(1), song(2), song(3), song(4), shuffle = intArrayOf(0, 2, 1, 3))
        assertMissing(1)
        assertEquals(listOf("3"), started)
        assertEquals(1, currentMediaItemIndex)
    }

    @Test fun shuffleEndsAtItsLastItemEvenWhenItIsFirstInTheList() = withPlayer {
        playQueue(missing(1), song(2), song(3), shuffle = intArrayOf(1, 2, 0))
        assertMissing(1)
        assertEquals(emptyList<String>(), started)
        assertFalse(playWhenReady)
        assertEquals(2, mediaItemCount)
        assertEquals("3", currentMediaItem?.mediaId)
    }

    @Test fun repeatAllWrapsPastAMissingFinalTrack() = withPlayer {
        playQueue(song(1), song(2), missing(3), start = 2, repeat = Player.REPEAT_MODE_ALL)
        assertMissing(3)
        assertEquals(listOf("1"), started)
        assertEquals(Player.REPEAT_MODE_ALL, repeatMode)
    }

    @Test fun repeatOneSkipsTheMissingTrackAndStaysEnabled() = withPlayer {
        playQueue(song(1), missing(2), song(3), start = 1, repeat = Player.REPEAT_MODE_ONE)
        assertMissing(2)
        assertEquals(listOf("3"), started)
        assertEquals(Player.REPEAT_MODE_ONE, repeatMode)
    }

    @Test fun entirelyMissingQueueStopsAfterOneAttemptPerTrackEvenOnRepeatAll() = withPlayer {
        playQueue(missing(1), missing(2), missing(3), repeat = Player.REPEAT_MODE_ALL)
        assertMissing(1, 2, 3)
        assertEquals(emptyList<String>(), started)
        assertFalse(playWhenReady)
        assertEquals(1, mediaItemCount)
        assertEquals("3", currentMediaItem?.mediaId)
    }

    private fun song(id: Int) = LocalSong(id.toLong(), "Track $id", "Fixture ${clip.lastPathSegment}", 3_000, clip)

    private fun missing(id: Int) = song(id).copy(uri = Uri.fromFile(File(app.cacheDir, "${UUID.randomUUID()}.wav")))

    private fun assertMissing(vararg ids: Int) {
        assertEquals(ids.map { it.toString() to PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND }, failures)
    }

    private suspend fun assertSavedQueue(vararg songs: LocalSong, index: Int) = withContext(Dispatchers.IO) {
        val dao = RexyDatabase.create(app).playback()
        val keys = songs.map { it.stableKey }
        withTimeout(10_000) {
            while (dao.readQueue().map { it.songKey } != keys) delay(20)
        }
        assertEquals(index, dao.readCheckpoint()?.currentIndex)
    }

    private suspend fun ExoPlayer.playQueue(
        vararg songs: LocalSong,
        start: Int = 0,
        repeat: Int = Player.REPEAT_MODE_OFF,
        shuffle: IntArray? = null
    ) {
        repeatMode = repeat
        shuffleModeEnabled = shuffle != null
        setMediaItems(buildPlaybackItems(songs.toList(), null, start, ListeningStart.QUEUE_START), start, 0L)
        if (shuffle != null) setShuffleOrder(DefaultShuffleOrder(shuffle, 0L))
        prepare()
        play()
        withTimeout(15_000) {
            while (failures.isEmpty() || (playWhenReady && !isPlaying && playbackState != Player.STATE_ENDED)) delay(20)
        }
    }

    private fun withPlayer(test: suspend ExoPlayer.(RexyPlaybackController) -> Unit) = runBlocking<Unit> {
        check(app.packageName == "com.rex.rexy.instrumented")
        clip = publishSilence(app, seconds = 3)
        try {
            withContext(Dispatchers.Main) {
                val controller = RexyPlaybackController(app)
                try {
                    withTimeout(10_000) { while (RexyPlaybackService.connectPlayer == null) delay(20) }
                    val player = (RexyPlaybackService.connectPlayer as ForwardingPlayer).wrappedPlayer as ExoPlayer
                    val listener = object : Player.Listener {
                        override fun onIsPlayingChanged(isPlaying: Boolean) {
                            if (isPlaying) started += player.currentMediaItem?.mediaId.orEmpty()
                        }

                        override fun onPlayerError(error: PlaybackException) {
                            failures += player.currentMediaItem?.mediaId.orEmpty() to error.errorCode
                        }
                    }
                    player.addListener(listener)
                    try {
                        player.test(controller)
                    } finally {
                        player.removeListener(listener)
                    }
                } finally {
                    RexyPlaybackService.connectPlayer?.apply {
                        pause()
                        clearMediaItems()
                        repeatMode = Player.REPEAT_MODE_OFF
                        shuffleModeEnabled = false
                        stop()
                    }
                    controller.release()
                    app.stopService(Intent(app, RexyPlaybackService::class.java))
                    withTimeout(10_000) { while (RexyPlaybackService.instance != null) delay(20) }
                }
            }
        } finally {
            app.contentResolver.delete(clip, null, null)
        }
    }
}
