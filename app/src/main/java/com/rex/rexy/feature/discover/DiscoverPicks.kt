package com.rex.rexy.feature.discover

import android.os.Trace
import android.util.Log
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.data.local.PlayEventDao
import com.rex.rexy.data.local.DISCOVER_FULL_LISTEN_MS
import com.rex.rexy.data.local.DISCOVER_MINIMUM_LISTEN_MS
import com.rex.rexy.data.local.DiscoverListening
import com.rex.rexy.data.local.stableKey
import java.util.Calendar
import java.util.concurrent.TimeUnit
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn

private data class DiscoverTime(val slot: DaySlot, val seed: Long, val nowMs: Long)

private val discoverTime = flow {
    while (true) {
        val now = Calendar.getInstance()
        val slot = slotFor(now.get(Calendar.HOUR_OF_DAY))
        emit(DiscoverTime(slot, dailyMixSeed(now, slot), now.timeInMillis))
        // Recheck local time at minute boundaries, including after clock or time-zone changes.
        delay(60_000L - Math.floorMod(now.timeInMillis, 60_000L))
    }
}.distinctUntilChanged()

internal fun observeDiscoverPicks(
    library: Flow<List<LocalSong>>,
    daoProvider: () -> PlayEventDao
): Flow<DiscoverPicks> =
    combine(library, observeListening(daoProvider), discoverTime) { songs, listening, time ->
        Trace.beginSection("Discover recommendations")
        try {
            buildPicks(songs, listening, time)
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

private fun observeListening(daoProvider: () -> PlayEventDao): Flow<List<DiscoverListening>> = flow {
    emitAll(daoProvider().observeDiscoverListening(DISCOVER_MINIMUM_LISTEN_MS, DISCOVER_FULL_LISTEN_MS))
}.catch { error ->
    Log.e("RexyDiscover", "Could not read listening history", error)
    emit(emptyList())
}.distinctUntilChanged().flowOn(Dispatchers.IO)

internal sealed interface DiscoverPicks {
    val slot: DaySlot

    data class ColdStart(override val slot: DaySlot) : DiscoverPicks

    data class Ready(
        override val slot: DaySlot,
        val rediscover: List<LocalSong>,
        val topArtist: String?,
        val moreFromArtist: List<LocalSong>,
        val deepListens: List<LocalSong>
    ) : DiscoverPicks
}

// Everything is seeded by day + time slot, so the mixes stay stable
// while you browse and refresh naturally as the day goes on.
private fun buildPicks(
    library: List<LocalSong>,
    listening: List<DiscoverListening>,
    time: DiscoverTime
): DiscoverPicks {
    val (slot, seed, nowMs) = time

    val bySong = listening.associateBy { it.songKey }
    val uniqueSongs = library.distinctBy(LocalSong::stableKey)
    val rediscoverCutoff = nowMs - TimeUnit.DAYS.toMillis(14)
    val rediscover = uniqueSongs.filter { song ->
        val plays = bySong[song.stableKey]
        plays != null && plays.meaningfulPlayCount > 0 && plays.lastPlayedAtMs <= rediscoverCutoff
    }.shuffled(Random(seed + 1)).take(12)

    val artistPicks = uniqueSongs
        .filter { it.displayArtist != "Unknown artist" }
        .groupBy { it.displayArtist }
        .mapNotNull { (artist, songs) ->
            val interests = songs.mapNotNull { bySong[it.stableKey]?.meaningfulPlayCount }.filter { it > 0 }
            val unheard = songs.filter { it.stableKey !in bySong }
            val total = interests.sum()
            if (interests.size >= 2 && total >= 3 && unheard.isNotEmpty()) {
                ArtistPicks(artist, total, unheard)
            } else null
        }
        .minWithOrNull(compareByDescending<ArtistPicks> { it.playCount }.thenBy { it.artist })

    if (rediscover.isEmpty() && artistPicks == null) {
        return DiscoverPicks.ColdStart(slot)
    }

    val deepListens = library
        .filter { it.durationMs >= 6 * 60_000L }
        .shuffled(Random(seed + 3))
        .take(12)

    return DiscoverPicks.Ready(
        slot = slot,
        rediscover = rediscover,
        topArtist = artistPicks?.artist,
        moreFromArtist = artistPicks?.songs?.shuffled(Random(seed + 2))?.take(12).orEmpty(),
        deepListens = deepListens
    )
}

private data class ArtistPicks(val artist: String, val playCount: Int, val songs: List<LocalSong>)
