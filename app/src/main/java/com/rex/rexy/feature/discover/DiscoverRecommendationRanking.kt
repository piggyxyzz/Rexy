package com.rex.rexy.feature.discover

import com.rex.rexy.data.local.DiscoverListeningEvent
import com.rex.rexy.data.local.ListeningEnd
import com.rex.rexy.data.local.ListeningEvidence
import com.rex.rexy.data.local.ListeningStart
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.data.local.SongListeningSummary
import com.rex.rexy.data.local.stableKey
import java.time.Instant
import java.time.ZoneId


internal const val DISCOVER_DAY_MS = 86_400_000L
internal const val DISCOVER_ACTIVITY_WINDOW_MS = 120 * DISCOVER_DAY_MS
private const val ARTIST_WINDOW_MS = 42 * DISCOVER_DAY_MS
private const val LONG_TRACK_MS = 360_000L
private const val LONG_ENGAGEMENT_MS = 120_000L
private const val RAIL_LIMIT = 12

internal data class DiscoverHistory(
    val summaries: List<SongListeningSummary>,
    val activity: List<DiscoverListeningEvent>
)

private enum class Exploration { UNHEARD, SAMPLED, PARTIAL, SUBSTANTIAL }

private data class TrackHistory(
    val summary: SongListeningSummary?,
    val meaningful: List<DiscoverListeningEvent>,
    val repeatedlySkipped: Boolean
) {
    val playCount = summary?.meaningfulPlayCount ?: 0
    val exploration = when {
        summary == null -> Exploration.UNHEARD
        playCount > 0 -> Exploration.SUBSTANTIAL
        summary.partialCount > 0 -> Exploration.PARTIAL
        else -> Exploration.SAMPLED
    }
    val lastMeaningfulAt = summary?.lastMeaningfulAt()

    fun engaged(nowMs: Long) = meaningful.filter {
        nowMs - it.listenedAtMs < ARTIST_WINDOW_MS && it.startReason != ListeningStart.AUTOMATIC_REPEAT
    }
}

internal fun buildDiscoverPicks(
    library: List<LocalSong>,
    history: DiscoverHistory,
    nowMs: Long
): DiscoverPicks {
    val songs = library.distinctBy(LocalSong::stableKey)
    val summaries = history.summaries.associateBy(SongListeningSummary::songKey)
    val activity = history.activity
        .filter { it.listenedAtMs <= nowMs && nowMs - it.startedAtMs <= DISCOVER_ACTIVITY_WINDOW_MS }
        .groupBy(DiscoverListeningEvent::songKey)
    val tracks = songs.associate { song ->
        val key = song.stableKey
        val summary = summaries[key]
        val events = activity[key].orEmpty()
        val lastMeaningful = summary?.lastMeaningfulAt()
        val repeatedSkips = events.asSequence()
            .filter { !it.meaningful && it.endReason == ListeningEnd.MANUAL_SKIP &&
                nowMs - it.listenedAtMs < ARTIST_WINDOW_MS && (lastMeaningful == null || it.listenedAtMs > lastMeaningful) }
            .map { it.listenedAtMs / DISCOVER_DAY_MS }.distinct().take(2).count() >= 2
        key to TrackHistory(summary, events.filter(DiscoverListeningEvent::meaningful), repeatedSkips)
    }
    val artists = discoverArtists(songs)
    val zone = ZoneId.systemDefault()
    val dayStartMs = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
        .atStartOfDay(zone).toInstant().toEpochMilli()
    val rediscover = rankRediscover(songs, tracks, nowMs, dayStartMs)
    val artist = rankArtist(artists, tracks, nowMs, dayStartMs)
    val deep = rankDeepListens(songs, artists, tracks, nowMs)
    val gems = rankHiddenGems(songs, tracks)

    val (displayedRediscover, more, deepListens, hiddenGems) =
        allocateRails(listOf(rediscover, artist?.songs.orEmpty(), deep), gems)

    if (displayedRediscover.isEmpty() && more.isEmpty() && deepListens.isEmpty() && hiddenGems.isEmpty()) {
        return when {
            tracks.values.any { it.playCount > 0 } -> DiscoverPicks.NoEligiblePicks
            tracks.values.any { it.summary != null } -> DiscoverPicks.ColdStart(ListeningEvidence.INSUFFICIENT)
            else -> DiscoverPicks.ColdStart(ListeningEvidence.NO_HISTORY)
        }
    }

    val shownArtist = artist?.takeIf { more.isNotEmpty() }
    return DiscoverPicks.Ready(displayedRediscover, shownArtist?.name, more, deepListens, shownArtist?.key,
        hiddenGems, more.firstOrNull()?.let { tracks.getValue(it.stableKey).playCount > 0 } ?: false)
}

private fun rankRediscover(
    songs: List<LocalSong>,
    tracks: Map<String, TrackHistory>,
    nowMs: Long,
    dayStartMs: Long
): List<LocalSong> {
    data class Candidate(val song: LocalSong, val score: Double, val lastMeaningful: Long)
    return songs.mapNotNull { song ->
        val track = tracks.getValue(song.stableKey)
        val summary = track.summary ?: return@mapNotNull null
        val last = track.lastMeaningfulAt ?: return@mapNotNull null
        if (track.repeatedlySkipped ||
            (summary.meaningfulPlayCount < 2 && track.meaningful.none(DiscoverListeningEvent::strong))) {
            return@mapNotNull null
        }

        val recentDays = track.meaningful.map(DiscoverListeningEvent::listenedAtMs).sortedDescending()
            .distinctBy { it / DISCOVER_DAY_MS }.take(5)
        val gaps = recentDays.zipWithNext { later, earlier -> later - earlier }.sorted()
        val waitMs = if (gaps.size >= 2) {
            val median = (gaps[gaps.lastIndex / 2] + gaps[gaps.size / 2]) / 2
            maxOf(3 * DISCOVER_DAY_MS, median * 2)
        } else 14 * DISCOVER_DAY_MS
        val idle = nowMs - last
        val quiet = nowMs - summary.lastExposureAtMs
        if (idle < waitMs || quiet < maxOf(3 * DISCOVER_DAY_MS, waitMs / 2)) return@mapNotNull null

        // Keep the order steady during the day while checking eligibility against actual elapsed time.
        val score = ((dayStartMs - last) / waitMs).coerceIn(0, 3) + summary.meaningfulPlayCount.coerceAtMost(4) * 0.35 +
            coverage(summary.maxSessionCoverageMs, song.durationMs) * 0.5
        Candidate(song, score, last)
    }.sortedWith(compareByDescending<Candidate> { it.score }
        .thenByDescending { it.lastMeaningful }.thenBy { it.song.stableKey }).map(Candidate::song)
}

private fun rankArtist(
    artists: List<DiscoverArtist>,
    tracks: Map<String, TrackHistory>,
    nowMs: Long,
    dayStartMs: Long
): DiscoverArtist? {
    data class Candidate(val artist: DiscoverArtist, val exploring: Boolean, val score: Double, val latest: Long)
    return artists.mapNotNull { artist ->
        val interest = artist.songs.flatMap { tracks.getValue(it.stableKey).engaged(nowMs) }
        val latest = interest.maxOfOrNull(DiscoverListeningEvent::listenedAtMs) ?: return@mapNotNull null
        val strongRecent = interest.any { nowMs - it.listenedAtMs < 14 * DISCOVER_DAY_MS && it.strong() }
        if (!strongRecent && (interest.size < 2 || nowMs - latest >= 28 * DISCOVER_DAY_MS)) return@mapNotNull null

        val available = artist.songs.filterNot { tracks.getValue(it.stableKey).repeatedlySkipped }
        val unexplored = available.filter { tracks.getValue(it.stableKey).playCount == 0 }
        val eligible = unexplored.ifEmpty {
            val mostPlayed = artist.songs.maxOf { tracks.getValue(it.stableKey).playCount }
            available.filter { tracks.getValue(it.stableKey).playCount < mostPlayed }
        }.sortedWith(compareBy<LocalSong> { tracks.getValue(it.stableKey).exploration }
            .thenBy { tracks.getValue(it.stableKey).playCount }
            .thenBy { tracks.getValue(it.stableKey).summary?.totalListenedMs ?: 0 }
            .thenBy(LocalSong::stableKey))
        if (eligible.isEmpty()) return@mapNotNull null

        val score = interest.groupBy { it.listenedAtMs / DISCOVER_DAY_MS }.values.sumOf { day ->
            val ageDays = (dayStartMs - day.maxOf(DiscoverListeningEvent::listenedAtMs))
                .coerceAtLeast(0) / DISCOVER_DAY_MS
            val recency = 1.0 / (1 shl (ageDays / 7).toInt())
            day.sumOf { event ->
                val intent = when (event.startReason) {
                    ListeningStart.MANUAL_SELECTION -> 0.75
                    ListeningStart.MANUAL_REPLAY -> 1.0
                    else -> 0.0
                }
                1.0 + event.listenedMs.coerceAtMost(120_000) / 120_000.0 +
                    0.75 * coverage(event.uniqueHeardMs, event.durationMs) + intent
            }.coerceAtMost(4.0) * recency
        }
        Candidate(artist.copy(songs = eligible), unexplored.isNotEmpty(), score, latest)
    }.minWithOrNull(compareByDescending<Candidate> { it.exploring }
        .thenByDescending { it.score }.thenByDescending { it.latest }
        .thenBy { it.artist.key })?.artist
}

private fun rankHiddenGems(songs: List<LocalSong>, tracks: Map<String, TrackHistory>): List<LocalSong> {
    val playedCounts = tracks.values.map(TrackHistory::playCount).filter { it > 0 }.sorted()
    val typicalPlays = playedCounts.getOrNull(playedCounts.size / 2) ?: return emptyList()
    return songs.filter {
        val track = tracks.getValue(it.stableKey)
        track.playCount < typicalPlays && !track.repeatedlySkipped
    }.sortedWith(compareBy<LocalSong> { tracks.getValue(it.stableKey).playCount }
        .thenBy { tracks.getValue(it.stableKey).summary?.lastExposureAtMs ?: Long.MIN_VALUE }
        .thenBy(LocalSong::stableKey))
}

private fun rankDeepListens(
    songs: List<LocalSong>,
    artists: List<DiscoverArtist>,
    tracks: Map<String, TrackHistory>,
    nowMs: Long
): List<LocalSong> {
    val longSongs = songs.filter(LocalSong::isDiscoverLongTrack)
    val engaged = longSongs.filter { song ->
        val track = tracks.getValue(song.stableKey)
        !track.repeatedlySkipped && track.engaged(nowMs).any {
            (it.durationMs <= 0 || it.durationMs >= LONG_TRACK_MS) &&
                (it.listenedMs >= LONG_ENGAGEMENT_MS || coverage(it.uniqueHeardMs, it.durationMs) >= 0.5)
        }
    }.mapTo(mutableSetOf(), LocalSong::stableKey)
    val related = artists.filter { artist -> artist.songs.any { it.stableKey in engaged } }
        .flatMap { it.songs }.mapTo(mutableSetOf(), LocalSong::stableKey)
    return longSongs.filter {
        (it.stableKey in engaged || it.stableKey in related) && !tracks.getValue(it.stableKey).repeatedlySkipped
    }.sortedWith(compareBy<LocalSong> { tracks.getValue(it.stableKey).exploration }
        .thenByDescending { it.stableKey in engaged }.thenBy(LocalSong::stableKey))
}

internal val LocalSong.isDiscoverLongTrack: Boolean get() = durationMs >= LONG_TRACK_MS

private fun allocateRails(rails: List<List<LocalSong>>, gems: List<LocalSong>): List<List<LocalSong>> {
    val reserved = mutableMapOf<String, Int>()
    fun reserve(index: Int, seen: MutableSet<String>): Boolean {
        val free = rails[index].firstOrNull { it.stableKey !in seen && it.stableKey !in reserved }
        if (free != null) {
            reserved[free.stableKey] = index
            return true
        }
        return rails[index].any { song ->
            val key = song.stableKey
            val owner = reserved[key]
            if (owner == null || !seen.add(key) || !reserve(owner, seen)) return@any false
            reserved[key] = index
            true
        }
    }
    // Reassign a slot only when its current rail has an alternative.
    rails.indices.sortedBy { rails[it].size }.forEach { reserve(it, mutableSetOf()) }
    val firstKeys = reserved.entries.associate { (key, index) -> index to key }
    val used = reserved.keys.toMutableSet()
    val dedicated = rails.mapIndexed { index, ranked ->
        ranked.asSequence()
            .filter { it.stableKey == firstKeys[index] || used.add(it.stableKey) }
            .take(RAIL_LIMIT).toList()
    }
    return dedicated + listOf(gems.asSequence().filter { used.add(it.stableKey) }.take(RAIL_LIMIT).toList())
}

internal fun DiscoverPicks.Ready.preferOutsideRankedPreview(ranked: List<LocalSong>): DiscoverPicks.Ready {
    if (ranked.isEmpty()) return this
    val shown = ranked.mapTo(HashSet(), LocalSong::stableKey)
    fun preferOtherSongs(rail: List<LocalSong>) = rail.filterNot { it.stableKey in shown }.ifEmpty { rail.take(1) }
    return copy(rediscover = preferOtherSongs(rediscover), moreFromArtist = preferOtherSongs(moreFromArtist),
        deepListens = preferOtherSongs(deepListens), hiddenGems = preferOtherSongs(hiddenGems))
}

private fun SongListeningSummary.lastMeaningfulAt(): Long? =
    listOfNotNull(lastMeaningfulListenAtMs, lastMeaningfulStartedAtMs).maxOrNull()

private fun DiscoverListeningEvent.strong(): Boolean =
    startReason == ListeningStart.MANUAL_SELECTION || startReason == ListeningStart.MANUAL_REPLAY ||
        naturalEnd || listenedMs >= 60_000 || coverage(uniqueHeardMs, durationMs) >= 0.5

private fun coverage(uniqueMs: Long?, durationMs: Long): Double =
    if (uniqueMs == null || durationMs <= 0) 0.0 else (uniqueMs.toDouble() / durationMs).coerceIn(0.0, 1.0)
