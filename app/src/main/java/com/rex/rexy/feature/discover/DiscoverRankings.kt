package com.rex.rexy.feature.discover

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalContext
import com.rex.rexy.data.local.ListeningQuery
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.data.local.RexyDatabase
import com.rex.rexy.data.local.mapData
import com.rex.rexy.data.local.observeMostPlayed
import com.rex.rexy.data.local.retain
import com.rex.rexy.data.local.stableKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext

internal data class DiscoverRankings(
    val library: List<LocalSong>,
    val recommendations: ListeningQuery<DiscoverPicks>,
    val playRanks: ListeningQuery<List<LocalSong>>
) {
    val picks get() = recommendations.data
    val mostPlayed get() = playRanks.data.orEmpty()
    val loading get() = recommendations == ListeningQuery.Loading || playRanks == ListeningQuery.Loading
    val unavailable get() = recommendations is ListeningQuery.Unavailable || playRanks is ListeningQuery.Unavailable

    fun withLibrary(songs: List<LocalSong>): DiscoverRankings = DiscoverLibrary(songs).reconcile(this)
}

private class DiscoverLibrary(val songs: List<LocalSong>) {
    private val available = songs.associateBy(LocalSong::stableKey)
    private val artists by lazy { discoverArtists(songs).associateBy(DiscoverArtist::key) }
    private fun current(older: List<LocalSong>) = older.mapNotNull { available[it.stableKey] }

    fun reconcile(rankings: DiscoverRankings): DiscoverRankings {
        val checkedPicks = rankings.recommendations.mapData { picks ->
            when (picks) {
                is DiscoverPicks.ColdStart, DiscoverPicks.NoEligiblePicks -> picks
                is DiscoverPicks.Ready -> {
                    val rediscover = current(picks.rediscover)
                    val deep = current(picks.deepListens).filter(LocalSong::isDiscoverLongTrack)
                    val gems = current(picks.hiddenGems)
                    val artist = picks.artistKey?.let { artists[it] }
                    val members = artist?.songs?.mapTo(HashSet(), LocalSong::stableKey).orEmpty()
                    val more = current(picks.moreFromArtist).filter { it.stableKey in members }
                    if (rediscover.isEmpty() && more.isEmpty() && deep.isEmpty() && gems.isEmpty()) {
                        DiscoverPicks.NoEligiblePicks
                    } else picks.copy(rediscover = rediscover, topArtist = (artist?.name ?: picks.topArtist).takeIf { more.isNotEmpty() },
                        moreFromArtist = more, deepListens = deep, hiddenGems = gems)
                }
            }
        }
        return DiscoverRankings(songs, checkedPicks, rankings.playRanks.mapData(::current))
    }
}

@Composable
internal fun rememberDiscoverRankings(songs: List<LocalSong>?, active: Boolean): State<DiscoverRankings?> {
    val context = LocalContext.current.applicationContext
    val latestSongs = rememberUpdatedState(songs)
    val running = active && !songs.isNullOrEmpty()
    return produceState<DiscoverRankings?>(null, context, running) {
        val library = snapshotFlow { latestSongs.value.orEmpty() }
        if (!running) {
            library.collectLatest { current ->
                val previous = value
                value = when {
                    current.isEmpty() -> null
                    previous != null && previous.library != current ->
                        withContext(Dispatchers.Default) { previous.withLibrary(current) }
                    else -> previous
                }
            }
            return@produceState
        }

        val database = { RexyDatabase.create(context) }
        var projection: DiscoverLibrary? = null
        combine(library, observeDiscoverPicks(library, database), observeMostPlayed(library) { database().playEvents() },
            ::DiscoverRankings).collectLatest { next ->
            val previous = value
            val nextValue = withContext(Dispatchers.Default) {
                val current = projection?.takeIf { it.songs === next.library }
                    ?: DiscoverLibrary(next.library).also { projection = it }
                current.reconcile(DiscoverRankings(next.library,
                    next.recommendations.retain(previous?.recommendations), next.playRanks.retain(previous?.playRanks)))
            }
            value = nextValue
        }
    }
}
