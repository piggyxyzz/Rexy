package com.rex.rexy.feature.discover

import android.os.Trace
import android.util.Log
import com.rex.rexy.data.local.ListeningEvidence
import com.rex.rexy.data.local.ListeningQuery
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.data.local.RexyDatabase
import com.rex.rexy.data.local.observeListeningQuery
import com.rex.rexy.data.local.readCachedListeningSummaries
import java.util.concurrent.Callable
import java.util.Calendar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

private const val HOUR_MS = 3_600_000L

private val discoverClock = flow {
    while (true) {
        emit(Unit)
        delay(HOUR_MS - Math.floorMod(System.currentTimeMillis(), HOUR_MS))
    }
}

internal fun observeDiscoverPicks(
    library: Flow<List<LocalSong>>,
    dbProvider: () -> RexyDatabase
): Flow<ListeningQuery<DiscoverPicks>> = flow {
    val statistics = observeListeningQuery({ Log.w("RexyDiscover", "Could not read listening history", it) }) {
        val db = dbProvider()
        val dao = db.playEvents()
        db.invalidationTracker.createFlow("play_events").conflate().map {
            db.runInTransaction(Callable {
                val now = System.currentTimeMillis()
                DiscoverHistory(
                    db.readCachedListeningSummaries(now),
                    dao.readDiscoverActivity(now - DISCOVER_ACTIVITY_WINDOW_MS)
                )
            })
        }
    }.flowOn(Dispatchers.IO)
    var previous: DiscoverPicks? = null
    emitAll(combine(library, statistics, discoverClock) { songs, state, _ ->
        when (state) {
            ListeningQuery.Loading -> ListeningQuery.Loading
            is ListeningQuery.Unavailable -> ListeningQuery.Unavailable(previous)
            is ListeningQuery.Available -> {
                Trace.beginSection("Discover recommendations")
                try {
                    val picks = buildDiscoverPicks(songs, state.data, System.currentTimeMillis())
                    previous = picks
                    ListeningQuery.Available(picks)
                } finally {
                    Trace.endSection()
                }
            }
        }
    })
}.distinctUntilChanged().flowOn(Dispatchers.Default)

internal enum class DaySlot(val startHour: Int, val greeting: String, val mixName: String) {
    Morning(5, "Good morning", "Morning mix"),
    Afternoon(12, "Good afternoon", "Afternoon mix"),
    Evening(17, "Good evening", "Evening mix"),
    Night(22, "Still up?", "Late night mix")
}

internal fun slotFor(hour: Int): DaySlot = when (hour) {
    in DaySlot.Morning.startHour until DaySlot.Afternoon.startHour -> DaySlot.Morning
    in DaySlot.Afternoon.startHour until DaySlot.Evening.startHour -> DaySlot.Afternoon
    in DaySlot.Evening.startHour until DaySlot.Night.startHour -> DaySlot.Evening
    else -> DaySlot.Night
}

internal fun dailyMixSeed(calendar: Calendar, slot: DaySlot): Long =
    calendar.get(Calendar.YEAR) * 1000L + calendar.get(Calendar.DAY_OF_YEAR) * 4L + slot.ordinal

internal sealed interface DiscoverPicks {
    data class ColdStart(val evidence: ListeningEvidence) : DiscoverPicks
    data object NoEligiblePicks : DiscoverPicks

    data class Ready(
        val rediscover: List<LocalSong>,
        val topArtist: String?,
        val moreFromArtist: List<LocalSong>,
        val deepListens: List<LocalSong>,
        val artistKey: String? = null,
        val hiddenGems: List<LocalSong> = emptyList(),
        val artistUsesFamiliarSongs: Boolean = false
    ) : DiscoverPicks
}
