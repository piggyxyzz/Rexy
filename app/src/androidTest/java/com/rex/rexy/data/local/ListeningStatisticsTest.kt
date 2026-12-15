package com.rex.rexy.data.local

import android.database.sqlite.SQLiteException
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ListeningStatisticsTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val started = System.currentTimeMillis() - 100_000

    @Test
    fun sqlAndKotlinAgreeAcrossThresholdsAndAllConsumers() = runBlocking<Unit>(Dispatchers.IO) {
        val db = Room.inMemoryDatabaseBuilder(context, RexyDatabase::class.java).build()
        try {
            val dao = db.playEvents()
            assertFalse(dao.hasRecordedListening())
            assertTrue(dao.observeListeningSummaries().first().isEmpty())
            // Includes the 5-second floor, exact half of odd durations, cap, and unknown duration fallback.
            val cases = listOf(
                Triple(3_000L, 3_000L, ListeningDepth.SAMPLE),
                Triple(9_000L, 4_999L, ListeningDepth.SAMPLE),
                Triple(9_000L, 5_000L, ListeningDepth.SUBSTANTIAL),
                Triple(10_001L, 5_000L, ListeningDepth.PARTIAL),
                Triple(10_001L, 5_001L, ListeningDepth.SUBSTANTIAL),
                Triple(30_001L, 15_000L, ListeningDepth.PARTIAL),
                Triple(30_001L, 15_001L, ListeningDepth.SUBSTANTIAL),
                Triple(60_001L, 29_999L, ListeningDepth.PARTIAL),
                Triple(60_001L, 30_000L, ListeningDepth.SUBSTANTIAL),
                Triple(120_000L, 30_000L, ListeningDepth.SUBSTANTIAL),
                Triple(0L, 29_999L, ListeningDepth.PARTIAL),
                Triple(0L, 30_000L, ListeningDepth.SUBSTANTIAL)
            )
            for ((index, case) in cases.withIndex()) {
                val (duration, elapsed, depth) = case
                assertEquals(depth, ListeningRules.depth(elapsed, duration))
                val event = event("case-$index", elapsed).copy(durationMs = duration)
                assertEquals(depth == ListeningDepth.SUBSTANTIAL, event.isMeaningful)
                repeat(2) { dao.insert(event) }
            }
            dao.insert(event("no-playback", 0))
            dao.insert(event("future", 30_000).copy(startedAtMs = System.currentTimeMillis() + 120_000))
            dao.insert(event("invalid-start", 30_000).copy(startedAtMs = 0))

            val summaries = dao.observeListeningSummaries().first().associateBy { it.songKey }
            val expectedMeaningful = cases.withIndex().filter { it.value.third == ListeningDepth.SUBSTANTIAL }
                .map { "case-${it.index}" }.toSet()
            assertEquals(cases.size, summaries.size)
            assertTrue(dao.hasRecordedListening())
            cases.forEachIndexed { index, (_, elapsed, depth) ->
                val summary = summaries.getValue("case-$index")
                assertEquals(2, summary.recordedSessionCount)
                assertEquals(elapsed * 2, summary.totalListenedMs)
                assertEquals(if (depth == ListeningDepth.SAMPLE) 2 else 0, summary.sampleCount)
                assertEquals(if (depth == ListeningDepth.PARTIAL) 2 else 0, summary.partialCount)
                assertEquals(if (depth == ListeningDepth.SUBSTANTIAL) 2 else 0, summary.meaningfulPlayCount)
            }
            assertEquals(expectedMeaningful, dao.observeMostPlayed(started - 1).first().map { it.songKey }.toSet())
            val home = dao.recentForMixes(started - 1, started + 1, 100)
            assertEquals(expectedMeaningful, home.map { it.songKey }.toSet())
            assertTrue(home.all { it.isMeaningful })
        } finally {
            db.close()
        }
    }

    @Test
    fun roomStatisticsRecoverWithoutPublishingAnEmptyHistory() = runBlocking<Unit>(Dispatchers.IO) {
        val db = Room.inMemoryDatabaseBuilder(context, RexyDatabase::class.java).build()
        try {
            db.playEvents().insert(event("retained", 35_000))
            var attempts = 0
            val states = observeListeningQuery(onFailure = {}, sleep = {}) {
                if (++attempts <= 2) throw SQLiteException("Fixture database unavailable")
                db.playEvents().observeListeningSummaries()
            }.take(3).toList()
            assertEquals(ListeningQuery.Loading, states[0])
            assertTrue(states[1] is ListeningQuery.Unavailable)
            assertEquals(1, states[2].data?.single()?.meaningfulPlayCount)
            assertEquals("retained", states[2].data?.single()?.songKey)
        } finally {
            db.close()
        }
    }

    @Test
    fun summariesKeepMeasuredSignalsAndUnknownLegacyFieldsSeparate() = runBlocking<Unit>(Dispatchers.IO) {
        val db = Room.inMemoryDatabaseBuilder(context, RexyDatabase::class.java).build()
        try {
            val dao = db.playEvents()
            dao.insert(event("legacy", 35_000))
            dao.insert(event("legacy-end", 35_000).copy(completed = true))
            dao.insert(event("sample", 2_000).copy(behavior = ListeningBehavior(depth = ListeningDepth.SAMPLE)))
            dao.insert(event("mixed", 30_000).copy(behavior = ListeningBehavior(
                depth = ListeningDepth.SUBSTANTIAL, uniqueHeardMs = 18_000, startReason = ListeningStart.MANUAL_SELECTION,
                endReason = ListeningEnd.MANUAL_SKIP, lastMeaningfulAtMs = started + 31_000
            )))
            dao.insert(event("mixed", 45_000).copy(startedAtMs = started + 50_000, completed = true,
                behavior = ListeningBehavior(
                    depth = ListeningDepth.SUBSTANTIAL, uniqueHeardMs = 32_000, startReason = ListeningStart.MANUAL_REPLAY,
                    endReason = ListeningEnd.NATURAL_END, lastMeaningfulAtMs = started + 96_000
                )))
            dao.insert(event("mixed", 8_000).copy(startedAtMs = started + 90_000,
                behavior = ListeningBehavior(depth = ListeningDepth.PARTIAL, endReason = ListeningEnd.INTERRUPTED)))
            val summaries = dao.observeListeningSummaries().first().associateBy { it.songKey }

            assertEquals(TrackExposure.UNHEARD, summaries["missing"].exposure)
            assertEquals(TrackExposure.SAMPLED_ONLY, summaries["sample"].exposure)
            assertNull(summaries.getValue("sample").lastRecommendationExposureStartedAtMs)
            assertEquals(TrackExposure.HEARD, summaries["mixed"].exposure)
            val mixed = summaries.getValue("mixed")
            assertEquals(83_000L, mixed.totalListenedMs)
            assertEquals(2, mixed.meaningfulPlayCount)
            assertEquals(1, mixed.partialCount)
            assertEquals(32_000L, mixed.maxSessionCoverageMs)
            assertEquals(started + 96_000, mixed.lastExposureAtMs)
            assertEquals(started + 96_000, mixed.lastMeaningfulListenAtMs)
            assertEquals(started + 50_000, mixed.lastMeaningfulStartedAtMs)
            assertEquals(started + 90_000, mixed.lastRecommendationExposureStartedAtMs)
            assertEquals(1, mixed.manualSelectionCount)
            assertEquals(1, mixed.manualReplayCount)
            assertEquals(1, mixed.manualSkipCount)
            assertEquals(1, mixed.naturalCompletionCount)

            val legacy = summaries.getValue("legacy")
            assertEquals(1, legacy.meaningfulPlayCount)
            assertEquals(started, legacy.lastMeaningfulStartedAtMs)
            assertNull(legacy.lastMeaningfulListenAtMs)
            assertNull(legacy.maxSessionCoverageMs)
            assertNull(legacy.manualSelectionCount)
            assertNull(legacy.manualReplayCount)
            assertNull(legacy.manualSkipCount)
            assertNull(legacy.naturalCompletionCount)
            assertEquals(1, summaries.getValue("legacy-end").naturalCompletionCount)
        } finally {
            db.close()
        }
    }

    private fun event(song: String, elapsed: Long) = PlayEvent(
        songKey = song, title = song, artist = "Artist", album = "Album", durationMs = 120_000,
        startedAtMs = started, listenedMs = elapsed, completed = false
    )
}
