package com.rex.rexy.playback

import org.junit.Assert.*
import org.junit.Test

class MemorySegmentTest {
    @Test fun boundsUsePlayableTimeAndRejectInvalidMoments() {
        assertEquals(79000L..94000L, memoryBounds(84000, 120000))
        assertEquals(0L..10040L, memoryBounds(40, 120000))
        assertEquals(115000L..120000L, memoryBounds(120000, 120000))
        assertEquals(0L..1L, memoryBounds(1, 1))
        assertNull(memoryBounds(-1, 5000))
        assertNull(memoryBounds(5001, 5000))
        assertNull(memoryBounds(0, 0))
        assertEquals(Long.MAX_VALUE, memoryBounds(Long.MAX_VALUE, Long.MAX_VALUE)?.last)
    }

    @Test fun seeksAndOriginalPositionsClampAndRoundTrip() {
        val moment = MemorySegment("moment", "song", 79000, 94000, "")
        assertEquals(79000L, moment.songPosition(0))
        assertEquals(94000L, moment.songPosition(Long.MAX_VALUE))
        assertEquals(0L, moment.segmentPosition(Long.MIN_VALUE))
        assertEquals(15000L, moment.segmentPosition(100000))
        assertEquals(81234L, moment.songPosition(moment.segmentPosition(81234)))
    }
}
