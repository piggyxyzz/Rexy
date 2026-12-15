package com.rex.rexy.playback

import com.rex.rexy.data.local.ListeningSong
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ListenAccumulatorTest {

    private var elapsed = 0L
    private val wallStart = 1_700_000_000_000L

    private val accumulator = ListenAccumulator(
        elapsedClock = { elapsed },
        wallClock = { wallStart + elapsed }
    )

    private val songA = ListeningSong("song-a", "A", "Artist", "Album", 60_000L)
    private val songB = ListeningSong("song-b", "B", "Artist", "Album", 90_000L)

    private fun advance(ms: Long) {
        elapsed += ms
    }

    @Test
    fun recordsListenedTimeOnSkip() {
        accumulator.switchTo(songA, isPlaying = true, previousCompleted = false)
        advance(40_000L)

        val draft = accumulator.finish(completed = false)

        assertNotNull(draft)
        assertEquals(songA, draft!!.song)
        assertEquals(40_000L, draft.listenedMs)
        assertEquals(false, draft.completed)
    }

    @Test
    fun shortListensStillFinalizeSoTheirCheckpointCanBeRemoved() {
        accumulator.switchTo(songA, isPlaying = true, previousCompleted = false)
        advance(ListenAccumulator.MIN_RECORD_MS - 1)

        assertEquals(ListenAccumulator.MIN_RECORD_MS - 1, accumulator.finish(completed = false)?.listenedMs)
    }

    @Test
    fun pausedTimeIsNotCounted() {
        accumulator.switchTo(songA, isPlaying = true, previousCompleted = false)
        val sessionId = accumulator.checkpoint()!!.sessionId
        advance(10_000L)
        accumulator.setPlaying(false)
        advance(60_000L)
        assertEquals(10_000L, accumulator.checkpoint()?.listenedMs)
        accumulator.setPlaying(true)
        advance(10_000L)

        val event = accumulator.finish(false)!!
        assertEquals(20_000L, event.listenedMs)
        assertEquals(sessionId, event.sessionId)
    }

    @Test
    fun switchingTracksFinishesThePreviousOne() {
        accumulator.switchTo(songA, isPlaying = true, previousCompleted = false)
        advance(30_000L)

        val first = accumulator.switchTo(
            songB,
            isPlaying = true,
            previousCompleted = true
        )
        advance(20_000L)
        val second = accumulator.finish(completed = false)

        assertEquals(songA, first!!.song)
        assertEquals(30_000L, first.listenedMs)
        assertEquals(true, first.completed)

        assertEquals(songB, second!!.song)
        assertNotEquals(first.sessionId, second.sessionId)
        assertEquals(20_000L, second.listenedMs)
        assertEquals(false, second.completed)
    }

    @Test
    fun startTimeIsWhenPlaybackFirstBegan() {
        accumulator.switchTo(songA, isPlaying = false, previousCompleted = false)
        advance(5_000L)               // sat paused on the track
        accumulator.setPlaying(true)
        advance(10_000L)

        val draft = accumulator.finish(false)!!

        assertEquals(wallStart + 5_000L, draft.startedAtMs)
    }

    @Test
    fun finishingTwiceOnlyRecordsOnce() {
        accumulator.switchTo(songA, isPlaying = true, previousCompleted = false)
        advance(30_000L)

        assertNotNull(accumulator.finish(completed = true))
        assertNull(accumulator.finish(completed = false))
        assertFalse(accumulator.hasTarget)
    }

    @Test
    fun playbackBeforeAnyTrackIsIgnored() {
        accumulator.setPlaying(true)
        advance(30_000L)

        assertNull(accumulator.finish(completed = false))
    }

    @Test
    fun replayAfterFinishStartsAFreshListen() {
        accumulator.switchTo(songA, isPlaying = true, previousCompleted = false)
        advance(30_000L)
        accumulator.finish(completed = true)

        accumulator.switchTo(songA, isPlaying = true, previousCompleted = false)
        advance(12_000L)

        assertEquals(12_000L, accumulator.finish(false)!!.listenedMs)
    }
}
