package com.rex.rexy.feature.discover

import android.net.Uri
import android.os.SystemClock
import android.util.Log
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.data.local.SongMemory
import com.rex.rexy.playback.MemoryCatalogSnapshot
import com.rex.rexy.playback.resolveMemory
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryRadioContextTest {
    private val song = LocalSong(10, "Fixture", "Artist", 60_000, Uri.parse("content://fixture/10"))
    private val today = ZonedDateTime.parse("2026-03-17T09:00+05:45[Asia/Kathmandu]")

    @Test fun anniversariesUseActualCreationDatesFromPreviousYears() {
        val saved = listOf(
            memory("last year", "2025-03-17T23:59:59.999+05:45").copy(updatedAtMs = today.toInstant().toEpochMilli()),
            memory("two years", "2024-03-17T00:00+05:45"),
            memory("unavailable", "2025-03-17T09:00+05:45", position = 70_000),
            memory("today", "2026-03-17T08:00+05:45"),
            memory("next year", "2027-03-17T08:00+05:45"),
            memory("tomorrow", "2026-03-18T08:00+05:45"),
            memory("wrong day", "2025-03-16T08:00+05:45"),
            memory("wrong month", "2025-02-17T08:00+05:45")
        )
        val data = catalog(saved)
        val anniversary = memoryCollections(data, today).single { it.kind == MemoryCollectionKind.OnThisDay }
        assertEquals(listOf("last year", "two years"), anniversary.memoryIds)
        assertEquals("On This Day", anniversary.title)
        assertEquals(30_000L, anniversary.durationMs)
        assertEquals(anniversary.id, memoryCollections(data, today.plusHours(8)).single { it.kind == anniversary.kind }.id)
        assertNotEquals(anniversary.id, memoryCollections(data, today.plusYears(1)).single { it.kind == anniversary.kind }.id)
        assertTrue(memoryCollections(data, today.minusDays(2)).none { it.kind == anniversary.kind })
        assertTrue(memoryCollections(MemoryCatalogSnapshot(3, emptyList()), today).isEmpty())
    }

    @Test fun rightNowMatchesExactlyTheCurrentPeriodOnEarlierLocalDates() {
        val times = listOf("00:00", "04:59:59.999", "05:00", "11:59:59.999", "12:00", "16:59:59.999",
            "17:00", "21:59:59.999", "22:00", "23:59:59.999")
        val yesterday = times.map { memory(it, "2026-03-16T$it+05:45") }
        val sameDay = memory("today", "2026-03-17T00:00+05:45")
        val future = memory("future", "2026-03-18T22:00+05:45")
        val data = catalog(yesterday + listOf(sameDay, future))
        val night = listOf(times[9], times[8], times[1], times[0])
        val expected = listOf(night, night, listOf(times[3], times[2]), listOf(times[3], times[2]),
            listOf(times[5], times[4]), listOf(times[5], times[4]), listOf(times[7], times[6]),
            listOf(times[7], times[6]), night, night)
        val mixes = times.mapIndexed { index, time ->
            val now = ZonedDateTime.parse("2026-03-17T$time+05:45[Asia/Kathmandu]")
            val mix = memoryCollections(data, now).single { it.kind == MemoryCollectionKind.RightNow }
            assertEquals(expected[index], mix.memoryIds)
            assertEquals(if (expected[index] == night) "After Hours" else "Right Now", mix.title)
            mix
        }
        assertEquals(5, mixes.map { it.id }.toSet().size)
        val afterMidnight = memoryCollections(data, today.plusDays(1).withHour(0))
            .single { it.kind == MemoryCollectionKind.RightNow }
        assertEquals(listOf("today") + night, afterMidnight.memoryIds)
        assertNotEquals(mixes.last().id, afterMidnight.id)
    }

    @Test fun leapDayAndTimezoneReclassifySavedInstants() {
        val leapDay = ZonedDateTime.parse("2024-02-29T10:00Z")
        val leap = catalog(listOf(
            memory("leap", "2020-02-29T12:00Z"),
            memory("feb28", "2024-02-28T12:00Z"),
            memory("march1", "2024-03-01T12:00Z")
        ))
        assertEquals(listOf("leap"), memoryCollections(leap, leapDay)
            .single { it.kind == MemoryCollectionKind.OnThisDay }.memoryIds)
        for (date in listOf(leapDay.minusDays(1), leapDay.plusDays(1))) {
            assertTrue(memoryCollections(leap, date).none { it.kind == MemoryCollectionKind.OnThisDay })
        }
        assertEquals(listOf("feb28"), memoryCollections(leap, leapDay.plusYears(1))
            .single { it.kind == MemoryCollectionKind.OnThisDay }.memoryIds)

        val utc = ZonedDateTime.parse("2026-01-01T08:00Z")
        val losAngeles = utc.withZoneSameInstant(ZoneId.of("America/Los_Angeles"))
        val data = catalog(listOf(
            memory("utc anniversary", "2025-01-01T02:00Z"),
            memory("local anniversary", "2025-01-02T02:00Z"),
            memory("night only", "2025-12-31T08:00Z"),
            memory("other", "2025-12-31T15:00Z")
        ))
        val original = memoryCollections(data, utc).single { it.kind == MemoryCollectionKind.OnThisDay }
        val translated = memoryCollections(data, losAngeles).single { it.kind == MemoryCollectionKind.OnThisDay }
        assertEquals(listOf("utc anniversary"), original.memoryIds)
        assertEquals(listOf("local anniversary"), translated.memoryIds)
        assertNotEquals(original.id, translated.id)
        assertEquals(listOf("night only"),
            memoryCollections(data, losAngeles).single { it.kind == MemoryCollectionKind.RightNow }.memoryIds)
        assertNotEquals(original.id, memoryCollections(data, utc.withZoneSameInstant(ZoneId.of("Etc/UTC")))
            .single { it.kind == MemoryCollectionKind.OnThisDay }.id)
    }

    @Test fun repeatedDstHoursBothBelongToNightAndReclassifyAtTheSpringBoundary() {
        val east = "[America/New_York]"
        val fall = catalog(listOf(memory("first", "2026-11-01T01:30-04:00$east"),
            memory("second", "2026-11-01T01:30-05:00$east"), memory("other", "2026-11-01T12:00-05:00$east")))
        assertEquals(listOf("second", "first"), memoryCollections(fall, ZonedDateTime.parse("2026-11-02T01:30-05:00$east"))
            .single { it.kind == MemoryCollectionKind.RightNow }.memoryIds)

        val spring = catalog(listOf(memory("overnight", "2026-03-07T04:59-05:00$east"),
            memory("morning", "2026-03-07T05:00-05:00$east")))
        for ((time, expected) in listOf("04:59-04:00" to "overnight", "05:00-04:00" to "morning")) {
            assertEquals(listOf(expected), memoryCollections(spring, ZonedDateTime.parse("2026-03-08T$time$east"))
                .single { it.kind == MemoryCollectionKind.RightNow }.memoryIds)
        }
    }

    @Test fun suppressesDuplicateCardsAndKeepsQualifyingSubsets() {
        val match = memory("match", "2025-03-17T09:00+05:45")
        val storedToday = memory("today", "2026-03-17T09:00+05:45")
        assertEquals(listOf(MemoryCollectionKind.YourMoments), memoryCollections(catalog(listOf(match)), today).map { it.kind })
        val distinct = memoryCollections(catalog(listOf(match, storedToday)), today)
        assertEquals(listOf(MemoryCollectionKind.YourMoments, MemoryCollectionKind.OnThisDay, MemoryCollectionKind.ThisMonth),
            distinct.map { it.kind })

        val otherMonth = memory("other month", "2025-03-17T08:00+05:45")
        val repeatsLookingBack = memoryCollections(catalog(listOf(match, otherMonth, storedToday)), today)
        assertTrue(repeatsLookingBack.any { it.kind == MemoryCollectionKind.LookingBack })
        assertTrue(repeatsLookingBack.none { it.kind == MemoryCollectionKind.OnThisDay || it.kind == MemoryCollectionKind.RightNow })
    }

    @Test fun capsBothMixesAndMeasuresGenerationFromResolvedCatalogs() {
        for (size in listOf(48, 1_200, 12_000)) {
            val saved = List(size) { index ->
                val date = today.minusYears(1).minusSeconds((index / 3).toLong())
                    .let { if (index % 2 == 0) it else it.plusDays(1) }
                memory(fixtureId(index), date)
            }
            val data = catalog(saved.reversed())
            val mixes = memoryCollections(data, today).associateBy { it.kind }
            assertEquals((0..22 step 2).map(::fixtureId), mixes.getValue(MemoryCollectionKind.OnThisDay).memoryIds)
            assertEquals((1..23 step 2).map(::fixtureId), mixes.getValue(MemoryCollectionKind.RightNow).memoryIds)
            val sparse = catalog(saved.take(2) + List(size - 2) { index ->
                memory("unrelated-$index", today.minusMonths(3).withHour(19).minusSeconds(index.toLong()))
            })
            for ((distribution, snapshot) in listOf("dense" to data, "sparse" to sparse)) {
                val samples = List(25) {
                    val start = SystemClock.elapsedRealtimeNanos()
                    memoryCollections(snapshot, today)
                    (SystemClock.elapsedRealtimeNanos() - start) / 1e6
                }.sorted()
                Log.i("RexyDejaVuBench", "moments=$size distribution=$distribution medianMs=${samples[12]} maxMs=${samples.last()}")
            }
        }
    }

    private fun catalog(saved: List<SongMemory>) = MemoryCatalogSnapshot(saved.size,
        saved.mapNotNull { resolveMemory(it, song, song.durationMs) })

    private fun fixtureId(index: Int) = "moment-${index.toString().padStart(5, '0')}"

    private fun memory(id: String, date: String, position: Long = 30_000) =
        memory(id, ZonedDateTime.parse(date), position)

    private fun memory(id: String, date: ZonedDateTime, position: Long = 30_000) = SongMemory(
        id, "song", song.title, song.artist, song.album, song.durationMs, "",
        date.toInstant().toEpochMilli(), date.toInstant().toEpochMilli(), position
    )
}
