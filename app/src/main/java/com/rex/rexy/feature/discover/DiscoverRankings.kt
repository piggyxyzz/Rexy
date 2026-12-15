package com.rex.rexy.feature.discover

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import com.rex.rexy.data.local.ListeningEvidence
import com.rex.rexy.data.local.ListeningQuery
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.data.local.RexyDatabase
import com.rex.rexy.data.local.mapData
import com.rex.rexy.data.local.observeMostPlayed
import com.rex.rexy.data.local.retain
import com.rex.rexy.data.local.stableKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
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

    fun withLibrary(songs: List<LocalSong>): DiscoverRankings {
        val available = songs.associateBy(LocalSong::stableKey)
        fun current(older: List<LocalSong>) = older.mapNotNull { available[it.stableKey] }
        val checkedPicks = recommendations.mapData { picks ->
            when (picks) {
                is DiscoverPicks.ColdStart -> picks
                is DiscoverPicks.Ready -> {
                    val rediscover = current(picks.rediscover)
                    val deep = current(picks.deepListens).filter(LocalSong::isDiscoverLongTrack)
                    val artist = picks.artistKey?.let { key -> discoverArtists(songs).firstOrNull { it.key == key } }
                    val members = artist?.songs?.mapTo(HashSet(), LocalSong::stableKey).orEmpty()
                    val more = current(picks.moreFromArtist).filter { it.stableKey in members }
                    if (rediscover.isEmpty() && more.isEmpty() && deep.isEmpty()) {
                        DiscoverPicks.ColdStart(ListeningEvidence.INSUFFICIENT)
                    } else picks.copy(rediscover = rediscover, topArtist = (artist?.name ?: picks.topArtist).takeIf { more.isNotEmpty() },
                        moreFromArtist = more, deepListens = deep)
                }
            }
        }
        return DiscoverRankings(songs, checkedPicks, playRanks.mapData(::current))
    }
}

@Composable
internal fun rememberDiscoverRankings(songs: List<LocalSong>?, active: Boolean): State<DiscoverRankings?> {
    val context = LocalContext.current.applicationContext
    return produceState<DiscoverRankings?>(null, context, songs, active) {
        if (songs.isNullOrEmpty()) {
            value = null
            return@produceState
        }
        val previous = value
        if (previous != null && previous.library != songs) {
            value = withContext(Dispatchers.Default) { previous.withLibrary(songs) }
        }
        if (!active) return@produceState
        val library = flowOf(songs)
        val database = { RexyDatabase.create(context) }
        combine(observeDiscoverPicks(library, database), observeMostPlayed(library) { database().playEvents() }, ::Pair)
            .collect { (picks, ranked) ->
                value = DiscoverRankings(songs, picks.retain(value?.recommendations), ranked.retain(value?.playRanks))
            }
    }
}
