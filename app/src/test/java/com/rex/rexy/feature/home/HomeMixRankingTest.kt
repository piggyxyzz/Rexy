package com.rex.rexy.feature.home

import com.rex.rexy.data.local.PlayEvent
import com.rex.rexy.feature.discover.DaySlot
import com.rex.rexy.feature.discover.dailyMixSeed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone
import kotlin.random.Random

class HomeMixRankingTest {
    private val day = Calendar.getInstance(TimeZone.getTimeZone("Asia/Kathmandu")).apply {
        clear()
        set(2026, Calendar.DECEMBER, 8)
    }
    private val keys = (1..20).map { "song-$it" }.toSet()

    @Test
    fun ranksFrequencyDurationAndCompletionWithinEachSlot() {
        val history = listOf(
            play("song-1", 8, 70_000), play("song-1", 8, 70_000),
            play("song-2", 8, 120_000, completed = true),
            play("song-3", 8, 30_000),
            play("song-20", 8, 29_999), play("song-20", 8, 29_999),
            play("song-3", 19, 120_000, completed = true), play("song-3", 19, 120_000),
            play("song-4", 19, 30_000)
        )
        val mixes = rankHomeMixes(keys, history, emptySet(), day).tracks
        assertEquals(listOf("song-1", "song-2", "song-3"), mixes.getValue(DaySlot.Morning).take(3))
        assertEquals(listOf("song-3", "song-4"), mixes.getValue(DaySlot.Evening).take(2))
    }

    @Test
    fun favoritesBreakTiesWithoutOutrankingStrongerListening() {
        val history = listOf(
            play("song-1", 8, 100_000), play("song-1", 8, 50_000),
            play("song-2", 8, 30_000), play("song-3", 8, 30_000)
        )
        val ranked = rankHomeMixes(keys, history, setOf("song-3"), day).tracks.getValue(DaySlot.Morning)
        assertEquals(listOf("song-1", "song-3", "song-2"), ranked.take(3))
    }

    @Test
    fun usesSeededFallbackWhenPlayableHistoryIsSparse() {
        val history = listOf(
            play("song-1", 8, 10_000), play("song-2", 8, 500), play("missing", 8, 120_000, true)
        )
        val ranked = rankHomeMixes(keys, history, setOf("song-2"), day).tracks
        for (slot in DaySlot.entries) {
            assertEquals(keys.sorted().shuffled(Random(dailyMixSeed(day, slot))), ranked.getValue(slot))
        }
    }

    @Test
    fun personalizedMixIsStableUniqueAndIncludesLessPlayedTracks() {
        val history = (1..14).flatMap { index ->
            List(3) { play("song-$index", 8, 60_000) }
        }
        val ranked = rankHomeMixes(keys, history, emptySet(), day).tracks.getValue(DaySlot.Morning)
        assertEquals(ranked, rankHomeMixes(keys.reversed().toSet(), history.reversed(), emptySet(), day).tracks
            .getValue(DaySlot.Morning))
        assertTrue(ranked.size < keys.size)
        assertEquals(ranked.size, ranked.toSet().size)
        val heard = history.map { it.songKey }.toSet()
        assertTrue(ranked.takeLast(3).any { it !in heard })
    }

    private fun play(key: String, hour: Int, listenedMs: Long, completed: Boolean = false): PlayEvent {
        val timestamp = (day.clone() as Calendar).apply {
            add(Calendar.DAY_OF_YEAR, -1)
            set(Calendar.HOUR_OF_DAY, hour)
        }
        return PlayEvent(
            songKey = key,
            title = key,
            artist = "Artist",
            album = "Album",
            durationMs = 120_000,
            startedAtMs = timestamp.timeInMillis,
            listenedMs = listenedMs,
            completed = completed
        )
    }
}
