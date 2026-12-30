package com.rex.rexy.benchmark

import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.data.local.LyricsEntry
import com.rex.rexy.data.local.RexyDatabase
import com.rex.rexy.data.local.stableKey
import com.rex.rexy.feature.search.LyricsSearchIndex
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class LyricsSearchBenchmarkTest {
    private fun report(metric: String) {
        Log.i("RexyLyricsBenchmark", metric)
        InstrumentationRegistry.getInstrumentation().sendStatus(0, Bundle().apply {
            putString("stream", "\n$metric")
        })
    }

    @Test fun coldIndexWarmMatchingAndRetainedHeap() = runBlocking(Dispatchers.Default) {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val db = RexyDatabase.create(app)
        val dao = db.lyrics()
        val queries = listOf(
            "never present in fixture",
            "end signal 00099",
            "paper kites drift",
            "dusk 23 end signal"
        )
        val filler = List(24) { line -> "Paper kites drift over a field of copper lanterns at dusk $line" }

        fun usedHeap(): Long {
            repeat(3) {
                Runtime.getRuntime().gc()
                SystemClock.sleep(30)
            }
            return Runtime.getRuntime().let { it.totalMemory() - it.freeMemory() }
        }

        for (count in listOf(1_000, 10_000)) {
            val songs = List(count) { index ->
                LocalSong(index.toLong(), "Fixture track $index", "Fixture artist", 180_000,
                    Uri.parse("content://test/benchmark/$index"), persistentKey = "lyric-benchmark-$index")
            }
            try {
                db.runInTransaction(Runnable {
                    songs.forEachIndexed { index, song ->
                        val token = index.toString().padStart(5, '0')
                        val lines = filler + "End signal $token"
                        val synced = index % 2 == 0
                        val payload = if (synced) {
                            val lrc = lines.mapIndexed { second, line ->
                                "[00:${second.toString().padStart(2, '0')}.00]$line"
                            }.joinToString("\n")
                            JSONObject().put("syncedLyrics", lrc)
                        } else {
                            JSONObject().put("plainLyrics", lines.joinToString("\n"))
                        }
                        dao.put(LyricsEntry(song.stableKey, "fetched", song.title, song.artist, song.album,
                            song.durationMs, payload.toString(), synced, null))
                    }
                })
                LyricsSearchIndex.build(app, songs.take(1)).match("paper kites drift") {}
                val baseline = usedHeap()
                val start = SystemClock.elapsedRealtimeNanos()
                val index = LyricsSearchIndex.build(app, songs)
                val coldMs = (SystemClock.elapsedRealtimeNanos() - start) / 1_000_000.0
                val retainedBytes = usedHeap() - baseline
                report("tracks=$count coldMs=$coldMs retainedBytes=$retainedBytes")

                queries.zip(listOf(0, 1, count, count)).forEach { (query, expected) ->
                    index.match(query) {}.firstOrNull()?.let { match ->
                        assertEquals(query, match.excerpt.substring(match.highlightStart, match.highlightEnd).lowercase())
                    }
                    repeat(5) { assertEquals(expected, index.match(query) {}.size) }
                    val times = List(30) {
                        val queryStart = SystemClock.elapsedRealtimeNanos()
                        val results = index.match(query) {}
                        val latency = (SystemClock.elapsedRealtimeNanos() - queryStart) / 1_000_000.0
                        assertEquals(expected, results.size)
                        latency
                    }.sorted()
                    report("tracks=$count hits=$expected query=$query p50Ms=${times[14]} p95Ms=${times[28]}")
                }
                val rebuildStart = SystemClock.elapsedRealtimeNanos()
                val rebuilt = LyricsSearchIndex.build(app, songs)
                val rebuildMs = (SystemClock.elapsedRealtimeNanos() - rebuildStart) / 1_000_000.0
                assertEquals(count, rebuilt.match("paper kites drift") {}.size)
                report("tracks=$count rebuildMs=$rebuildMs")
            } finally {
                db.runInTransaction(Runnable { songs.forEach { dao.removeDownloaded(it.stableKey) } })
            }
        }
    }
}
