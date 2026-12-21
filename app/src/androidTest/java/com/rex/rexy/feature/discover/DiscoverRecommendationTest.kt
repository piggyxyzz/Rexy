package com.rex.rexy.feature.discover

import android.net.Uri
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.rex.rexy.data.local.DiscoverListeningEvent
import com.rex.rexy.data.local.ListeningDepth
import com.rex.rexy.data.local.ListeningEnd
import com.rex.rexy.data.local.ListeningEvidence
import com.rex.rexy.data.local.ListeningQuery
import com.rex.rexy.data.local.ListeningRules
import com.rex.rexy.data.local.ListeningStart
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.data.local.PlayEvent
import com.rex.rexy.data.local.ListeningBehavior
import com.rex.rexy.data.local.RexyDatabase
import com.rex.rexy.data.local.SongListeningSummary
import com.rex.rexy.data.local.stableKey
import com.rex.rexy.data.metadata.MusicMetadata
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicInteger

@RunWith(AndroidJUnit4::class)
class DiscoverRecommendationTest {
    private val now = 20_800 * DISCOVER_DAY_MS + 12 * 3_600_000L

    @Test
    fun freshAndSmallLibrariesDoNotInventContent() {
        val a = song(1, "Band", 420_000)
        val b = song(2, "Band", 420_000)
        assertEquals(DiscoverPicks.ColdStart(ListeningEvidence.NO_HISTORY), picks(emptyList(), listen(a, 0)))
        assertEquals(DiscoverPicks.ColdStart(ListeningEvidence.NO_HISTORY), picks(listOf(a, b)))
        assertEquals(DiscoverPicks.ColdStart(ListeningEvidence.INSUFFICIENT), picks(listOf(a, b), listen(a, 0, elapsed = 4_000)))
        assertEquals(DiscoverPicks.NoEligiblePicks,
            picks(listOf(a), listen(a, 0, start = ListeningStart.MANUAL_SELECTION)))
        val casual = picks(listOf(a, b), listen(a, 0)) as DiscoverPicks.Ready
        assertEquals(listOf(b), casual.hiddenGems)
        assertTrue(casual.moreFromArtist.isEmpty())
    }

    @Test
    fun firstDayStrongSelectionOrTwoRealPlaysOfTheSameSongCanOpenArtistRail() {
        val a = song(1, "Band")
        val b = song(2, "Band")
        val chosen = picks(listOf(a, b), listen(a, 0, start = ListeningStart.MANUAL_SELECTION)) as DiscoverPicks.Ready
        assertEquals(listOf(b), chosen.moreFromArtist)
        assertTrue(chosen.rediscover.isEmpty())
        assertTrue(chosen.deepListens.isEmpty())

        val twice = picks(listOf(a, b), listen(a, 0), listen(a, 1)) as DiscoverPicks.Ready
        assertEquals(listOf(b), twice.moreFromArtist)
        val repeated = picks(listOf(a, b), listen(a, 0),
            listen(a, 1, start = ListeningStart.AUTOMATIC_REPEAT)) as DiscoverPicks.Ready
        assertTrue(repeated.moreFromArtist.isEmpty())
        assertEquals(listOf(b), repeated.hiddenGems)
    }

    @Test
    fun recentArtistInterestOutranksAFormerHabitAndIgnoresLifetimeVolume() {
        val old = song(1, "Old favorite")
        val oldExtra = song(2, "Old favorite")
        val current = song(3, "Current artist")
        val currentExtra = song(4, "Current artist")
        val library = listOf(old, oldExtra, current, currentExtra)
        val history = history(List(50) { listen(old, 80 - it) } +
            listOf(listen(old, 20), listen(old, 21), listen(current, 0, start = ListeningStart.MANUAL_REPLAY)))
        val ready = buildDiscoverPicks(library, history, now) as DiscoverPicks.Ready
        assertEquals("Current artist", ready.topArtist)
        assertEquals(listOf(currentExtra), ready.moreFromArtist)
        assertEquals(ready, buildDiscoverPicks(library.reversed(), history, now + 3_600_000))
    }

    @Test
    fun artistPrefersUnheardThenSampledThenPartialAndWithholdsOnlyRepeatedExplicitSkips() {
        val a = song(1, "Band")
        val unheard = song(2, "Band")
        val sampled = song(3, "Band")
        val partial = song(4, "Band")
        val avoided = song(5, "Band")
        val library = listOf(a, unheard, sampled, partial, avoided)
        val seed = listen(a, 0, start = ListeningStart.MANUAL_SELECTION)
        val sample = listen(sampled, 1, elapsed = 2_000, end = ListeningEnd.MANUAL_SKIP)
        val secondVisit = listen(partial, 1, elapsed = 12_000, end = ListeningEnd.QUEUE_CHANGE)
        val skip = listen(avoided, 1, elapsed = 3_000, end = ListeningEnd.MANUAL_SKIP)
        val singleSkip = picks(library, seed, sample, secondVisit, skip) as DiscoverPicks.Ready
        assertEquals(listOf(unheard, sampled, avoided, partial), singleSkip.moreFromArtist)
        val repeatedSkip = skip.copy(startedAtMs = now - 3 * DISCOVER_DAY_MS, listenedAtMs = now - 3 * DISCOVER_DAY_MS)
        val repeated = picks(library, seed, sample, secondVisit, skip, repeatedSkip)
            as DiscoverPicks.Ready
        assertEquals(listOf(unheard, sampled, partial), repeated.moreFromArtist)
        assertEquals(DiscoverPicks.NoEligiblePicks, picks(listOf(a, avoided),
            seed, skip, repeatedSkip))
    }

    @Test
    fun familiarArtistPicksStayBelowThatArtistsUsualFavorites() {
        val favorite = song(1, "Band")
        val lighter = song(2, "Band")
        val repeated = song(3, "Band")
        val equalFavorite = song(4, "Band")
        val other = song(5, "Other")
        val library = listOf(favorite, lighter, repeated, equalFavorite, other)
        val events = List(3) { listen(favorite, it) } + List(3) { listen(equalFavorite, it) } +
            listOf(listen(lighter, 1), listen(repeated, 1), listen(repeated, 2))
        val familiar = buildDiscoverPicks(library, history(events), now) as DiscoverPicks.Ready
        assertEquals(listOf(lighter, repeated), familiar.moreFromArtist)
        assertTrue(familiar.artistUsesFamiliarSongs)
        assertEquals(listOf(other), familiar.hiddenGems)
        assertTrue(familiar.rediscover.isEmpty())

        val newSong = song(6, "Band")
        val exploring = buildDiscoverPicks(library + newSong, history(events), now) as DiscoverPicks.Ready
        assertEquals(listOf(newSong), exploring.moreFromArtist)
        assertTrue(!exploring.artistUsesFamiliarSongs)
    }

    @Test
    fun hiddenGemsUseRelativePlaysAndExcludeRepeatedManualSkips() {
        val favorite = song(1, "Favorite")
        val anotherFavorite = song(2, "Other favorite")
        val rare = song(3, "Rare")
        val unheard = song(4, "Unheard")
        val avoided = song(5, "Avoided")
        val sameDaySkip = song(6, "Sampled")
        val library = listOf(favorite, anotherFavorite, rare, unheard, avoided, sameDaySkip)
        val events = List(3) { listen(favorite, it) } + List(4) { listen(anotherFavorite, it) } +
            List(2) { listen(sameDaySkip, 0, elapsed = 2_000, end = ListeningEnd.MANUAL_SKIP) } +
            listOf(listen(rare, 1), listen(avoided, 1, elapsed = 2_000, end = ListeningEnd.MANUAL_SKIP),
                listen(avoided, 2, elapsed = 2_000, end = ListeningEnd.MANUAL_SKIP))
        val result = buildDiscoverPicks(library, history(events), now) as DiscoverPicks.Ready
        assertEquals(listOf(unheard, sameDaySkip, rare), result.hiddenGems)
        assertTrue(result.moreFromArtist.isEmpty())
    }

    @Test
    fun largeLibraryPicksAreBoundedDistinctAndStableWithinTheDay() {
        val library = (1L..3_000L).map { song(it, "Artist ${it / 30}") }
        val first = library.first()
        val underplayed = library[50]
        val events = history(List(5) { listen(first, it, start = ListeningStart.MANUAL_SELECTION) } +
            listOf(listen(underplayed, 1)))
        val result = buildDiscoverPicks(library, events, now) as DiscoverPicks.Ready
        assertEquals(12, result.moreFromArtist.size)
        assertEquals(12, result.hiddenGems.size)
        assertEquals(24, (result.moreFromArtist + result.hiddenGems).map(LocalSong::stableKey).distinct().size)
        assertEquals(result, buildDiscoverPicks(library.reversed(), events, now + 3_600_000))
    }

    @Test
    fun rediscoverUsesCadenceAndDoesNotConfuseUnheardOrRecentlySampledTracksWithForgottenOnes() {
        val daily = song(1, "Daily")
        val occasional = song(2, "Occasional")
        val revisited = song(3, "Revisited")
        val unheard = song(4, "Unheard")
        val library = listOf(daily, occasional, revisited, unheard)
        val events = listOf(
            listen(daily, 6), listen(daily, 7), listen(daily, 8),
            listen(occasional, 20), listen(occasional, 45), listen(occasional, 70),
            listen(revisited, 20), listen(revisited, 21), listen(revisited, 22),
            listen(revisited, 1, elapsed = 2_000)
        )
        val ready = picks(library, *events.toTypedArray()) as DiscoverPicks.Ready
        assertEquals(listOf(daily), ready.rediscover)
        val later = buildDiscoverPicks(library, history(events), now + 45 * DISCOVER_DAY_MS) as DiscoverPicks.Ready
        assertTrue(later.rediscover.contains(occasional))
    }

    @Test
    fun restoredHistoryUsesRecordedStartsAndMeasuredMeaningfulTimeWinsWhenNewer() {
        val legacy = song(1, "Legacy")
        val recent = song(2, "Measured")
        val listening = history(listOf(listen(legacy, 160), listen(legacy, 180), listen(recent, 18), listen(recent, 21)))
        val summaries = listening.summaries.map {
            if (it.songKey == recent.stableKey) {
                it.copy(lastMeaningfulListenAtMs = now - DISCOVER_DAY_MS, lastExposureAtMs = now - DISCOVER_DAY_MS)
            } else it
        }
        val ready = buildDiscoverPicks(listOf(legacy, recent), DiscoverHistory(summaries, emptyList()), now) as DiscoverPicks.Ready
        assertEquals(listOf(legacy), ready.rediscover)
        assertTrue(ready.moreFromArtist.isEmpty())
        assertTrue(ready.deepListens.isEmpty())
    }

    @Test
    fun deepListensIsIndependentAndRequiresRelevantLongEngagement() {
        val long = song(1, "Unknown artist", 420_000)
        val unrelated = song(2, "Elsewhere", 480_000)
        val ready = picks(listOf(long, unrelated), listen(long, 0, elapsed = 130_000)) as DiscoverPicks.Ready
        assertEquals(listOf(long), ready.deepListens)
        assertNull(ready.topArtist)
        assertTrue(ready.rediscover.isEmpty())
        val brief = picks(listOf(long, unrelated), listen(long, 0, elapsed = 32_000)) as DiscoverPicks.Ready
        assertTrue(brief.deepListens.isEmpty())
        val renewed = picks(listOf(long, unrelated), listen(long, 1, elapsed = 2_000, end = ListeningEnd.MANUAL_SKIP),
            listen(long, 3, elapsed = 2_000, end = ListeningEnd.MANUAL_SKIP), listen(long, 0, elapsed = 130_000))
            as DiscoverPicks.Ready
        assertEquals(listOf(long), renewed.deepListens)
    }

    @Test
    fun eligibleRailsUseDifferentTracksWhenAlternativesExist() {
        val long = song(1, "Ensemble", 420_000)
        val next = song(2, "Ensemble", 420_000)
        val third = song(3, "Ensemble", 420_000)
        val short = song(4, "Ensemble")
        val library = listOf(long, next, third, short)
        val ready = picks(library, listen(long, 15, elapsed = 130_000), listen(long, 16, elapsed = 130_000),
            listen(short, 0, start = ListeningStart.MANUAL_SELECTION)) as DiscoverPicks.Ready
        assertEquals(listOf(long), ready.rediscover)
        assertEquals(listOf(next), ready.moreFromArtist)
        assertEquals(listOf(third), ready.deepListens)
    }

    @Test
    fun mostPlayedOverlapIsAvoidedWithoutHidingEligibleRails() {
        val earlier = song(1, "Band")
        val another = song(2, "Band")
        val ready = DiscoverPicks.Ready(listOf(earlier, another), null, emptyList(), listOf(earlier))
        val display = ready.preferOutsideRankedPreview(listOf(earlier))
        assertEquals(listOf(another), display.rediscover)
        assertEquals(listOf(earlier), display.deepListens)
    }

    @Test
    fun verifiedArtistAliasesJoinButAmbiguousNamesAndLibraryChangesDoNotLeaveAStaleRail() {
        val id = "c0ccb807-7fd4-4fe2-be48-27bf045b3e96"
        val otherId = "ed029c81-d71a-4ce8-a6b0-b79377c19193"
        val a = verified(song(1, "Credit One"), id)
        val alias = verified(song(2, "Credit Two"), id)
        val different = verified(song(3, "Credit One"), otherId)
        val ambiguous = song(4, "Credit One")
        val library = listOf(a, alias, different, ambiguous)
        val ready = picks(library, listen(a, 0, start = ListeningStart.MANUAL_SELECTION)) as DiscoverPicks.Ready
        assertEquals(listOf(alias), ready.moreFromArtist)

        val published = DiscoverRankings(library, ListeningQuery.Available(ready), ListeningQuery.Available(emptyList()))
        val renamed = alias.copy(artist = "Corrected", enrichedMetadata = alias.enrichedMetadata!!.copy(artist = "Corrected"))
        val reconciled = published.withLibrary(listOf(a, renamed, different, ambiguous)).picks as DiscoverPicks.Ready
        assertEquals(listOf(renamed), reconciled.moreFromArtist)
        val withoutArtist = published.withLibrary(listOf(a, different, ambiguous)).picks as DiscoverPicks.Ready
        assertNull(withoutArtist.topArtist)
        assertTrue(withoutArtist.moreFromArtist.isEmpty())
        assertEquals(setOf(different, ambiguous), withoutArtist.hiddenGems.toSet())
    }

    @Test
    fun libraryOnlyChangesReuseTheListeningSnapshot() = runBlocking<Unit> {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val activityQueries = AtomicInteger()
        val database = Room.inMemoryDatabaseBuilder(context, RexyDatabase::class.java)
            .setQueryCallback({ sql, _ ->
                if ("AS listenedAtMs" in sql && "FROM play_events" in sql) activityQueries.incrementAndGet()
            }, Executor { it.run() })
            .build()
        val first = song(1, "Band")
        val candidate = song(2, "Band")
        val latest = candidate.copy(title = "Updated fixture")
        val library = MutableStateFlow(listOf(first, candidate))
        try {
            withContext(Dispatchers.IO) {
                database.playEvents().insert(PlayEvent(songKey = first.stableKey, title = first.title,
                    artist = first.artist, album = first.album, durationMs = first.durationMs,
                    startedAtMs = System.currentTimeMillis() - 60_000, listenedMs = 35_000, completed = false,
                    behavior = ListeningBehavior(startReason = ListeningStart.MANUAL_SELECTION)))
            }
            val results = Channel<DiscoverPicks.Ready>(Channel.UNLIMITED)
            val observer = launch {
                observeDiscoverPicks(library) { database }.collect { result ->
                    (result.data as? DiscoverPicks.Ready)?.let { results.send(it) }
                }
            }
            try {
                assertEquals(listOf(candidate), withTimeout(5_000) { results.receive() }.moreFromArtist)
                assertEquals(1, activityQueries.get())
                library.value = listOf(first, latest)
                assertEquals(listOf(latest), withTimeout(5_000) { results.receive() }.moreFromArtist)
                assertEquals(1, activityQueries.get())
            } finally {
                observer.cancel()
                observer.join()
            }
        } finally {
            database.close()
        }
    }

    @Test
    fun failedStatisticsStayUnavailableUntilARealRead() = runBlocking<Unit> {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = Room.inMemoryDatabaseBuilder(context, RexyDatabase::class.java).build()
        try {
            var attempts = 0
            val states = withTimeout(12_000) {
                observeDiscoverPicks(flowOf(listOf(song(1, "Band")))) {
                    if (++attempts <= 2) error("Fixture statistics unavailable")
                    database
                }.take(3).toList()
            }
            assertEquals(ListeningQuery.Loading, states[0])
            assertTrue(states[1] is ListeningQuery.Unavailable)
            assertNull(states[1].data)
            assertEquals(DiscoverPicks.ColdStart(ListeningEvidence.NO_HISTORY), states[2].data)
        } finally {
            database.close()
        }
    }

    private fun picks(library: List<LocalSong>, vararg activity: DiscoverListeningEvent): DiscoverPicks =
        buildDiscoverPicks(library, history(activity.toList()), now)

    private fun song(id: Long, artist: String, duration: Long = 120_000): LocalSong =
        LocalSong(id, "Song $id", artist, duration, Uri.parse("content://fixture/$id"), "Album", persistentKey = "song-$id")

    private fun verified(song: LocalSong, id: String): LocalSong =
        song.copy(enrichedMetadata = MusicMetadata("recording", song.title, song.artist, listOf(id), null, null, null, null))

    private fun listen(
        song: LocalSong,
        daysAgo: Int,
        elapsed: Long = 32_000,
        start: ListeningStart? = null,
        end: ListeningEnd? = null
    ) = DiscoverListeningEvent(song.stableKey, now - daysAgo * DISCOVER_DAY_MS, elapsed, song.durationMs, null, start, end,
        now - daysAgo * DISCOVER_DAY_MS, ListeningRules.depth(elapsed, song.durationMs) == ListeningDepth.SUBSTANTIAL,
        end == ListeningEnd.NATURAL_END)

    private fun history(activity: List<DiscoverListeningEvent>): DiscoverHistory {
        val summaries = activity.groupBy(DiscoverListeningEvent::songKey).map { (key, events) ->
            val meaningful = events.filter(DiscoverListeningEvent::meaningful)
            val samples = events.count { it.listenedMs < ListeningRules.SAMPLE_LIMIT_MS }
            SongListeningSummary(
                key, events.size, meaningful.size, events.sumOf(DiscoverListeningEvent::listenedMs),
                samples, events.size - meaningful.size - samples, events.maxOf(DiscoverListeningEvent::listenedAtMs),
                null, meaningful.maxOfOrNull(DiscoverListeningEvent::listenedAtMs),
                events.filter { it.listenedMs >= ListeningRules.SAMPLE_LIMIT_MS }.maxOfOrNull(DiscoverListeningEvent::listenedAtMs),
                events.mapNotNull(DiscoverListeningEvent::uniqueHeardMs).maxOrNull(), null, null, null, null
            )
        }
        return DiscoverHistory(summaries, activity)
    }
}
