package com.rex.rexy.feature.discover

import android.os.Trace
import com.rex.rexy.data.local.LocalSong
import java.util.Calendar
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn

private data class DiscoverTime(val slot: DaySlot, val seed: Long)

private val discoverTime = flow {
    while (true) {
        val now = Calendar.getInstance()
        val slot = slotFor(now.get(Calendar.HOUR_OF_DAY))
        emit(DiscoverTime(slot, dailyMixSeed(now, slot)))
        // Recheck local time at minute boundaries, including after clock or time-zone changes.
        delay(60_000L - Math.floorMod(now.timeInMillis, 60_000L))
    }
}.distinctUntilChanged()

internal fun observeDiscoverPicks(
    library: Flow<List<LocalSong>>,
    history: Flow<List<LocalSong>>,
    favorites: Flow<List<LocalSong>>
): Flow<DiscoverPicks> =
    combine(library, history, favorites, discoverTime) { songs, recent, liked, time ->
        Trace.beginSection("Discover recommendations")
        try {
            buildPicks(songs, recent, liked, time)
        } finally {
            Trace.endSection()
        }
    }
        .distinctUntilChanged()
        .flowOn(Dispatchers.Default)

internal enum class DaySlot(val greeting: String, val mixName: String) {
    Morning("Good morning", "Morning mix"),
    Afternoon("Good afternoon", "Afternoon mix"),
    Evening("Good evening", "Evening mix"),
    Night("Still up?", "Late night mix")
}

internal fun slotFor(hour: Int): DaySlot = when (hour) {
    in 5..11 -> DaySlot.Morning
    in 12..16 -> DaySlot.Afternoon
    in 17..21 -> DaySlot.Evening
    else -> DaySlot.Night
}

internal fun dailyMixSeed(calendar: Calendar, slot: DaySlot): Long =
    calendar.get(Calendar.YEAR) * 1000L + calendar.get(Calendar.DAY_OF_YEAR) * 4L + slot.ordinal

internal data class DiscoverPicks(
    val slot: DaySlot,
    val rediscover: List<LocalSong>,
    val topArtist: String?,
    val moreFromArtist: List<LocalSong>,
    val deepListens: List<LocalSong>
)

// Everything is seeded by day + time slot, so the mixes stay stable
// while you browse and refresh naturally as the day goes on.
private fun buildPicks(
    library: List<LocalSong>,
    history: List<LocalSong>,
    favorites: List<LocalSong>,
    time: DiscoverTime
): DiscoverPicks {
    val (slot, seed) = time

    val known = (history + favorites).map { it.uri }.toSet()
    val fresh = library.filter { it.uri !in known }
    val rediscover = (if (fresh.size >= 6) fresh else library)
        .shuffled(Random(seed + 1))
        .take(12)

    val topArtist = (history + favorites)
        .map { it.artist }
        .filter { it != "Unknown artist" }
        .groupingBy { it }
        .eachCount()
        .maxByOrNull { it.value }
        ?.key

    val moreFromArtist = topArtist
        ?.let { artist ->
            library
                .filter { it.artist == artist }
                .shuffled(Random(seed + 2))
                .take(12)
        }
        .orEmpty()

    val deepListens = library
        .filter { it.durationMs >= 6 * 60_000L }
        .shuffled(Random(seed + 3))
        .take(12)

    return DiscoverPicks(
        slot = slot,
        rediscover = rediscover,
        topArtist = topArtist,
        moreFromArtist = moreFromArtist,
        deepListens = deepListens
    )
}

