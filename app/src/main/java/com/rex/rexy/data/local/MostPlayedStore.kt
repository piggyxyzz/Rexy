package com.rex.rexy.data.local

import android.util.Log
import android.os.Trace
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.flow.transformLatest
import java.util.concurrent.TimeUnit

private val rankingWindowMs = TimeUnit.DAYS.toMillis(30)
internal const val DISCOVER_MINIMUM_LISTEN_MS = 5_000L
internal const val DISCOVER_FULL_LISTEN_MS = 30_000L

internal fun observeMostPlayed(
    library: Flow<List<LocalSong>>,
    daoProvider: () -> PlayEventDao
): Flow<List<LocalSong>> =
    combine(
        rankedSongKeys(daoProvider),
        library.distinctUntilChanged().map { songs ->
            Trace.beginSection("Discover Most Played library index")
            try {
                songs.associateBy(LocalSong::stableKey)
            } finally {
                Trace.endSection()
            }
        }
    ) { keys, available ->
        keys.mapNotNull(available::get)
    }.distinctUntilChanged().flowOn(Dispatchers.Default).catch { error ->
        Log.e("RexyMostPlayed", "Could not read listening ranks", error)
        emit(emptyList())
    }

@OptIn(ExperimentalCoroutinesApi::class)
private fun rankedSongKeys(daoProvider: () -> PlayEventDao): Flow<List<String>> = flow {
    val dao = daoProvider()
    while (true) {
        val cutoff = System.currentTimeMillis() - rankingWindowMs
        dao.observeMostPlayed(cutoff, DISCOVER_MINIMUM_LISTEN_MS, DISCOVER_FULL_LISTEN_MS)
            .transformLatest<List<MostPlayedRank>, List<String>?> { ranking ->
                emit(ranking.map { it.songKey })
                val oldest = ranking.minOfOrNull { it.oldestStartedAtMs } ?: awaitCancellation()
                // Rebind the date cutoff when a counted play ages out, even without a new play.
                delay((oldest + rankingWindowMs - System.currentTimeMillis()).coerceAtLeast(1L))
                emit(null)
            }
            .takeWhile { it != null }
            .collect { emit(requireNotNull(it)) }
    }
}.distinctUntilChanged()
