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
import com.rex.rexy.data.local.PlayEvent
import com.rex.rexy.data.local.RexyDatabase
import com.rex.rexy.data.local.stableKey
import com.rex.rexy.feature.discover.DaySlot
import com.rex.rexy.feature.discover.dailyMixSeed
import com.rex.rexy.feature.discover.slotFor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import com.rex.rexy.data.local.MusicCollections
import kotlinx.coroutines.withContext
import java.util.Calendar
import kotlin.random.Random

private const val HISTORY_DAYS = 60
private const val HISTORY_LIMIT = 5_000
private const val FALLBACK_SIZE = 30
private const val PERSONALIZED_SIZE_LIMIT = 24

private class SlotListening {
    val scores = mutableMapOf<String, Double>()
    var plays = 0
}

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
internal fun rememberHomeMixes(library: List<LocalSong>, active: Boolean = true): List<HomeMix> {
    val context = LocalContext.current.applicationContext
    var mixes by remember { mutableStateOf(emptyList<HomeMix>()) }
    var previousDay by remember(library) { mutableStateOf<Long?>(null) }
    LaunchedEffect(context, library, active) {
        if (library.isEmpty()) {
            mixes = emptyList()
            return@LaunchedEffect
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
                val (events, favorites) = withContext<Pair<List<PlayEvent>, Set<String>>>(Dispatchers.IO) {
                    try {
                        val db = RexyDatabase.create(context)
                        db.playEvents().recentForMixes(historyStart.timeInMillis, cutoff, HISTORY_LIMIT) to
                            db.favorites().readAll().mapTo(mutableSetOf()) { it.songKey }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        Log.w("RexyHomeMixes", "Could not read listening history", error)
                        emptyList<PlayEvent>() to emptySet()
                    }
                }
                mixes = withContext(Dispatchers.Default) {
                    val songsByKey = library.associateBy(LocalSong::stableKey)
                    rankHomeMixes(songsByKey.keys, events, favorites, today).map { (slot, keys) ->
                        HomeMix(slot, keys.map(songsByKey::getValue), dailyMixSeed(today, slot))
                    }
                }
                previousDay = cutoff
            }
            // Notice day and time-zone changes without observing the live play log.
            delay(60_000L - Math.floorMod(now.timeInMillis, 60_000L))
        }
    }
    return if (library.isEmpty()) emptyList() else mixes
}

internal fun rankHomeMixes(
    availableKeys: Set<String>,
    events: List<PlayEvent>,
    favorites: Set<String>,
    day: Calendar
): Map<DaySlot, List<String>> {
    val bySlot = DaySlot.entries.associateWith { SlotListening() }
    val totalPlays = mutableMapOf<String, Int>()
    val eventTime = Calendar.getInstance(day.timeZone)
    for (event in events) {
        if (event.songKey !in availableKeys) continue
        val minimum = if (event.durationMs > 0) (event.durationMs / 2).coerceIn(1L, 5_000L) else 5_000L
        if (event.listenedMs < minimum) continue

        eventTime.timeInMillis = event.startedAtMs
        val slot = bySlot.getValue(slotFor(eventTime.get(Calendar.HOUR_OF_DAY)))
        val listened = event.listenedMs.coerceAtMost(120_000L) / 120_000.0
        val weight = 1.0 + listened + if (event.completed) 0.75 else 0.0
        slot.scores.merge(event.songKey, weight, Double::plus)
        slot.plays++
        totalPlays.merge(event.songKey, 1, Int::plus)
    }

    val canonicalOrder = availableKeys.sorted()
    return bySlot.mapValues { (slot, listening) ->
        val random = Random(dailyMixSeed(day, slot))
        val seededOrder = canonicalOrder.shuffled(random)
        if (listening.plays < 3 || listening.scores.size < 2) {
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
}
