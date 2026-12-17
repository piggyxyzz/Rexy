package com.rex.rexy.playback

import com.rex.rexy.data.local.ListeningDepth
import com.rex.rexy.data.local.ListeningEnd
import com.rex.rexy.data.local.ListeningSong
import com.rex.rexy.data.local.ListeningStart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ListeningBehaviorTest {
    private var time = 0L
    private val wallStart = 1_000_000L
    private val tracker = ListenAccumulator({ time }, { wallStart + time })
    private val song = ListeningSong("key", "Song", "Artist", "Album", 60_000)

    @Test
    fun seeksAndRepeatedContentDoNotInflateUniqueCoverage() {
        tracker.switchTo(song, true, false, ListeningStart.MANUAL_SELECTION, positionMs = 0)
        time += 6_000
        tracker.observePosition(6_000, 1f)
        tracker.resetPosition(30_000)
        time += 4_000
        tracker.observePosition(34_000, 1f)
        tracker.resetPosition(2_000)
        time += 4_000
        tracker.observePosition(6_000, 1f)

        val event = tracker.finish(false, ListeningEnd.MANUAL_SKIP)!!
        assertEquals(14_000L, event.listenedMs)
        assertEquals(10_000L, event.behavior?.uniqueHeardMs)
        assertEquals(6_000L, event.behavior?.lastPositionMs)
        assertEquals(ListeningDepth.PARTIAL, event.behavior?.depth)
        assertEquals(ListeningStart.MANUAL_SELECTION, event.behavior?.startReason)
        assertEquals(ListeningEnd.MANUAL_SKIP, event.behavior?.endReason)
        assertNull(event.behavior?.lastMeaningfulAtMs)
    }

    @Test
    fun pausedAndInterruptedTimeIsExcludedAndMeaningfulTimestampStaysAtPlayback() {
        tracker.switchTo(song, true, false, positionMs = 0)
        time += 4_000
        tracker.observePosition(4_000, 1f)
        assertEquals(ListeningDepth.SAMPLE, tracker.checkpoint()?.behavior?.depth)
        tracker.setPlaying(false)
        time += 60_000
        assertEquals(4_000L, tracker.checkpoint()?.listenedMs)
        tracker.setPlaying(true, 4_000)
        time += 26_000
        tracker.observePosition(30_000, 1f)
        assertTrue(tracker.interrupt())
        assertFalse(tracker.interrupt())
        tracker.setPlaying(false)
        val meaningful = wallStart + time
        time += 90_000

        val event = tracker.finish(false, ListeningEnd.SHUTDOWN)!!
        assertEquals(wallStart, event.startedAtMs)
        assertEquals(30_000L, event.listenedMs)
        assertEquals(30_000L, event.behavior?.uniqueHeardMs)
        assertEquals(1, event.behavior?.interruptionCount)
        assertEquals(ListeningDepth.SUBSTANTIAL, event.behavior?.depth)
        assertEquals(meaningful, event.behavior?.lastMeaningfulAtMs)
    }

    @Test
    fun unexplainedJumpIsNotCoverageAndSpeedDoesNotChangeElapsedTime() {
        tracker.switchTo(song, true, false, positionMs = 0)
        time += 1_000
        tracker.observePosition(20_000, 1f)
        assertNull(tracker.checkpoint()?.behavior?.uniqueHeardMs)
        time += 1_000
        tracker.observePosition(22_000, 2f)
        val event = tracker.finish(true, ListeningEnd.NATURAL_END)!!
        assertEquals(2_000L, event.listenedMs)
        assertEquals(2_000L, event.behavior?.uniqueHeardMs)
    }

    @Test
    fun boundedRangeUnionNeverCountsUnheardGaps() {
        val heard = HeardContent()
        repeat(150) { index -> heard.add(index * 10L, index * 10L + 5) }
        assertEquals(640L, heard.uniqueMs)
        heard.add(0, 15)
        heard.add(1_300, 1_305)
        heard.add(1_300, 1_305)
        assertEquals(650L, heard.uniqueMs)
    }
}
