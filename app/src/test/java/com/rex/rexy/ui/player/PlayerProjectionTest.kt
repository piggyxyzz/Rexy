package com.rex.rexy.ui.player

import com.rex.rexy.data.lyrics.LyricLine
import org.junit.Assert.assertEquals
import org.junit.Test

class PlayerProjectionTest {
    @Test fun queueMoveMatchesRemoveAndInsertInBothDirections() {
        val rows = (0..12).toList()
        for (from in rows) for (to in rows) {
            val expected = rows.toMutableList().apply { add(to, removeAt(from)) }
            assertEquals(expected, rows.map(QueueMove(from, to)::sourceIndex))
        }
    }

    @Test fun highlightFollowsLastEqualTimestampAndBackwardSeeks() {
        val lines = listOf(120L, 200L, 200L, 500L).map { LyricLine(it, "line") }
        assertEquals(-1, activeLyricIndex(emptyList(), 0L))
        for (time in listOf(0L, 120L, 199L, 200L, 499L, 500L, Long.MAX_VALUE, 200L, 1L)) {
            assertEquals(lines.indexOfLast { it.timeMs <= time }, activeLyricIndex(lines, time))
        }
    }
}
