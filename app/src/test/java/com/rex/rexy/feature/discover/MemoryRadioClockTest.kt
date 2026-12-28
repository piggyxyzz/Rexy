package com.rex.rexy.feature.discover

import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test

class MemoryRadioClockTest {
    @Test fun usesLocalMidnightAndAllSharedSlotBoundaries() {
        for ((start, end) in listOf("00:00" to "05:00", "05:00" to "12:00", "12:00" to "17:00",
            "17:00" to "22:00")) {
            assertBoundary("2026-12-31T$start+05:45", "2026-12-31T$end+05:45")
        }
        assertBoundary("2026-12-31T22:00+05:45", "2027-01-01T00:00+05:45")
        assertBoundary("2024-02-28T23:59+05:45", "2024-02-29T00:00+05:45")
        assertBoundary("2024-02-29T23:59+05:45", "2024-03-01T00:00+05:45")
        assertBoundary("2025-02-28T23:59+05:45", "2025-03-01T00:00+05:45")
    }

    @Test fun wakesAtOffsetChangesAndThenAtTheNextLocalBoundary() {
        val eastern = "[America/New_York]"
        assertBoundary("2026-03-08T01:59-05:00$eastern", "2026-03-08T03:00-04:00$eastern")
        assertBoundary("2026-03-08T03:00-04:00$eastern", "2026-03-08T05:00-04:00$eastern")
        assertBoundary("2026-11-01T01:59-04:00$eastern", "2026-11-01T01:00-05:00$eastern")
        assertBoundary("2026-11-01T01:00-05:00$eastern", "2026-11-01T05:00-05:00$eastern")
        val apia = "[Pacific/Apia]"
        assertBoundary("2011-12-29T23:59-10:00$apia", "2011-12-31T00:00+14:00$apia")
    }

    @Test fun samplesAgainWhenTheBoundaryTimerFires() = runBlocking {
        val before = ZonedDateTime.parse("2026-12-31T23:59:59.990+05:45")
        val after = before.plusNanos(10_000_000)
        val inputs = listOf(before, after).iterator()
        val samples = withTimeout(2_000) { memoryRadioClock(flowOf(Unit), inputs::next).take(2).toList() }
        assertEquals(listOf(before, after), samples)
    }

    @Test fun clockAndTimezoneSignalsReplaceThePendingBoundary() = runBlocking {
        val changes = Channel<Unit>(Channel.UNLIMITED)
        val samples = Channel<ZonedDateTime>(Channel.UNLIMITED)
        var time = ZonedDateTime.parse("2026-03-17T21:30+05:45[Asia/Kathmandu]")
        val observation = launch { memoryRadioClock(changes.receiveAsFlow()) { time }.collect { samples.send(it) } }
        try {
            withTimeout(2_000) {
                changes.send(Unit)
                assertEquals(time, samples.receive())
                time = time.minusHours(9)
                changes.send(Unit)
                assertEquals(time, samples.receive())
                time = time.withZoneSameInstant(ZoneId.of("America/Los_Angeles"))
                changes.send(Unit)
                assertEquals(time, samples.receive())
                time = time.plusDays(20)
                changes.send(Unit)
                assertEquals(time, samples.receive())
            }
        } finally {
            observation.cancel()
        }
    }

    private fun assertBoundary(now: String, next: String) {
        assertEquals(ZonedDateTime.parse(next).toInstant(), nextMemoryRadioBoundary(ZonedDateTime.parse(now)))
    }
}
