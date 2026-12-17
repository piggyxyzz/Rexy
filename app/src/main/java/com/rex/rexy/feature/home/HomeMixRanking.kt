package com.rex.rexy.feature.home

import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.data.local.ListeningEvidence
import com.rex.rexy.data.local.ListeningQuery
import com.rex.rexy.data.local.MusicCollections
import com.rex.rexy.data.local.PlayEvent
import com.rex.rexy.data.local.RexyDatabase
import com.rex.rexy.data.local.isMeaningful
import com.rex.rexy.data.local.mapData
import com.rex.rexy.data.local.observeListeningQuery
import com.rex.rexy.data.local.reachedNaturalEnd
import com.rex.rexy.data.local.retain
import com.rex.rexy.data.local.stableKey
import com.rex.rexy.feature.discover.DaySlot
import com.rex.rexy.feature.discover.dailyMixSeed
import com.rex.rexy.feature.discover.slotFor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import java.util.Calendar
import kotlin.random.Random

private const val HISTORY_DAYS = 60
private const val HISTORY_LIMIT = 5_000 // Cap the recent history window before selecting meaningful plays.
private const val FALLBACK_SIZE = 30
private const val PERSONALIZED_SIZE_LIMIT = 24

private class SlotListening {
    val scores = mutableMapOf<String, Double>()
    var plays = 0
    val hasEnoughEvidence get() = plays >= 3 && scores.size >= 2
}

internal data class HomeMixResult(val mixes: List<HomeMix>, val evidence: ListeningEvidence)
internal data class HomeMixRanking(val tracks: Map<DaySlot, List<String>>, val personalized: Boolean)

@Composable
internal fun currentGreeting(): String {
    val initial = remember { slotFor(Calendar.getInstance().get(Calendar.HOUR_OF_DAY)).greeting }
    val greeting by produceState(initial) {
        while (true) {
            val now = Calendar.getInstance()
            value = slotFor(now.get(Calendar.HOUR_OF_DAY)).greeting
            delay(60_000L - Math.floorMod(now.timeInMillis, 60_000L))
        }
    }
    return greeting
}

@Composable
internal fun rememberHomeMixes(
    library: List<LocalSong>,
    active: Boolean = true
): ListeningQuery<HomeMixResult> {
    val context = LocalContext.current.applicationContext
    var result by remember { mutableStateOf<ListeningQuery<HomeMixResult>>(ListeningQuery.Loading) }
    var previousDay by remember(library) { mutableStateOf<Long?>(null) }
    LaunchedEffect(context, library, active) {
        if (library.isEmpty()) {
            result = ListeningQuery.Loading
            return@LaunchedEffect
        }
        val previous = result
        if (previous.data != null) {
            result = withContext(Dispatchers.Default) {
                val available = library.associateBy(LocalSong::stableKey)
                previous.mapData { snapshot ->
                    snapshot.copy(mixes = snapshot.mixes.map { mix ->
                        mix.copy(songs = mix.songs.mapNotNull { available[it.stableKey] })
                    }.filter { it.songs.isNotEmpty() })
                }
            }
        }
        if (!active) return@LaunchedEffect
        // Wait for the favorites migration before reading the daily mix inputs.
        MusicCollections.libraryReady.first { it }
        while (true) {
            val now = Calendar.getInstance()
            val today = (now.clone() as Calendar).apply {
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            val cutoff = today.timeInMillis
            if (cutoff != previousDay) {
                // Exclude today's playback so starting a new listen cannot reorder today's mixes.
                val historyStart = (today.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -HISTORY_DAYS) }
                val update = observeListeningQuery<HomeMixResult>({ Log.w("RexyHomeMixes", "Could not read listening history", it) }) {
                    flow {
                        val db = RexyDatabase.create(context)
                        val dao = db.playEvents()
                        val events = dao.recentForMixes(historyStart.timeInMillis, cutoff, HISTORY_LIMIT)
                        val hasHistory = events.isNotEmpty() || dao.hasRecordedListening()
                        val favorites = db.favorites().readAll().mapTo(mutableSetOf()) { it.songKey }
                        val snapshot = withContext(Dispatchers.Default) {
                            val songsByKey = library.associateBy(LocalSong::stableKey)
                            val ranking = rankHomeMixes(songsByKey.keys, events, favorites, today)
                            val evidence = when {
                                ranking.personalized -> ListeningEvidence.READY
                                hasHistory -> ListeningEvidence.INSUFFICIENT
                                else -> ListeningEvidence.NO_HISTORY
                            }
                            HomeMixResult(ranking.tracks.map { (slot, keys) ->
                                HomeMix(slot, keys.map(songsByKey::getValue), dailyMixSeed(today, slot))
                            }, evidence)
                        }
                        emit(snapshot)
                    }
                }.flowOn(Dispatchers.IO).first { it != ListeningQuery.Loading }
                result = update.retain(result)
                if (update is ListeningQuery.Available) previousDay = cutoff
            }
            // Notice day and time-zone changes without observing the live play log.
            delay(60_000L - Math.floorMod(now.timeInMillis, 60_000L))
        }
    }
    return if (library.isEmpty()) ListeningQuery.Loading else result
}

internal fun rankHomeMixes(
    availableKeys: Set<String>,
    events: List<PlayEvent>,
    favorites: Set<String>,
    day: Calendar
): HomeMixRanking {
    val bySlot = DaySlot.entries.associateWith { SlotListening() }
    val totalPlays = mutableMapOf<String, Int>()
    val eventTime = Calendar.getInstance(day.timeZone)
    for (event in events) {
        if (event.songKey !in availableKeys || !event.isMeaningful) continue

        eventTime.timeInMillis = event.startedAtMs
        val slot = bySlot.getValue(slotFor(eventTime.get(Calendar.HOUR_OF_DAY)))
        val listened = event.listenedMs.coerceAtMost(120_000L) / 120_000.0
        // Home weights duration and the recorded end signal within each time slot.
        val weight = 1.0 + listened + if (event.reachedNaturalEnd == true) 0.75 else 0.0
        slot.scores.merge(event.songKey, weight, Double::plus)
        slot.plays++
        totalPlays.merge(event.songKey, 1, Int::plus)
    }

    val canonicalOrder = availableKeys.sorted()
    val tracks = bySlot.mapValues { (slot, listening) ->
        val random = Random(dailyMixSeed(day, slot))
        val seededOrder = canonicalOrder.shuffled(random)
        if (!listening.hasEnoughEvidence) {
            seededOrder.take(FALLBACK_SIZE)
        } else {
            val size = (availableKeys.size * 2 / 3).coerceIn(4, PERSONALIZED_SIZE_LIMIT)
                .coerceAtMost(availableKeys.size)
            val varietyCount = size / 4
            val ranked = seededOrder.sortedByDescending { key ->
                (listening.scores[key] ?: 0.0) + if (key in favorites) 0.35 else 0.0
            }
            val familiar = ranked.take(size - varietyCount)
            val remaining = ranked.drop(familiar.size)
            val variety = remaining.sortedBy { totalPlays[it] ?: 0 }
                .take(maxOf(varietyCount, (remaining.size + 1) / 2))
                .shuffled(random)
                .take(varietyCount)
            familiar + variety
        }
    }
    return HomeMixRanking(tracks, bySlot.values.any { it.hasEnoughEvidence })
}
