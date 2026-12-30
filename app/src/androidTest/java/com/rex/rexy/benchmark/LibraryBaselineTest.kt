package com.rex.rexy.benchmark

import android.content.ContentUris
import android.content.ContentValues
import android.net.Uri
import android.os.Debug
import android.os.SystemClock
import android.provider.MediaStore
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import com.rex.rexy.data.local.ListeningStart
import com.rex.rexy.data.local.LocalArtworkReader
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.data.local.songsByUri
import com.rex.rexy.data.local.IndexedLibrary
import com.rex.rexy.data.local.LocalSongReader
import com.rex.rexy.data.local.PlaybackQueueEntry
import com.rex.rexy.data.local.hasMusicReadPermission
import com.rex.rexy.data.local.libraryGeneration
import com.rex.rexy.data.local.stableKey
import com.rex.rexy.feature.library.LibrarySort
import com.rex.rexy.feature.library.buildLibraryGroups
import com.rex.rexy.feature.library.sortedForLibrary
import com.rex.rexy.feature.search.buildSearchMatches
import com.rex.rexy.feature.search.buildSearchIndex
import com.rex.rexy.feature.search.resolveSearchPlayback
import com.rex.rexy.playback.SavedPlayback
import com.rex.rexy.playback.buildPlaybackItems
import com.rex.rexy.playback.resolvePlaybackQueue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import java.util.UUID

internal val baselineSizes = listOf(100, 1_000, 5_000, 10_000, 25_000, 50_000)

internal fun requestedBaselineSizes(): List<Int> =
    InstrumentationRegistry.getArguments().getString("baselineSizes")?.split(",")
        ?.map(String::toInt)?.also { check(it.isNotEmpty() && it.all(baselineSizes::contains)) }
        ?: baselineSizes

internal fun baselineSongs(count: Int): List<LocalSong> = List(count) { i ->
    val number = (i * 7919L % count).toString().padStart(5, '0')
    LocalSong(
        i.toLong(), "Track $number", "Artist ${i % 500}", 180_000L + i,
        Uri.parse("file:///rexy-baseline/$i.mp3"), "Album ${i / 10}", albumId = i / 10L + 1
    )
}

internal const val BASELINE_TAG = "RexyBaseline"

class LibraryBaselineTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext
    private val selectedMetrics =
        InstrumentationRegistry.getArguments().getString("baselineMetrics")?.split(",")?.toSet()

    @Test fun sampleSearchAndTitleSortStacks() {
        check(app.packageName == "com.rex.rexy.instrumented")
        val songs = baselineSongs(5_000)
        fun sample(name: String, operation: () -> Unit) {
            val counts = mutableMapOf<String, Int>()
            val worker = Thread { repeat(4) { operation() } }
            worker.start()
            while (worker.isAlive) {
                Thread.sleep(11)
                val stack = worker.stackTrace
                if (stack.isEmpty()) continue
                val normalized = stack.any { it.className.endsWith(".SongKey") && it.methodName == "normalize" }
                val getter = stack.firstOrNull { it.className.endsWith(".LocalSong") && it.methodName.startsWith("getDisplay") }
                val phase = when {
                    stack.any { "TimSort" in it.className } -> "sort"
                    stack.any { it.methodName == "scoreOf" } -> "score"
                    else -> "other"
                }
                val bucket = "$phase/${getter?.methodName ?: "other"}/${if (normalized) "normalize" else "other"}"
                counts[bucket] = (counts[bucket] ?: 0) + 1
            }
            Log.i(BASELINE_TAG, "profile name=$name samples=${counts.values.sum()} stacks=$counts")
        }
        sample("search_broad") { check(buildSearchMatches(songs, "Track") {}.songs.size == songs.size) }
        sample("title_sort") { check(songs.sortedForLibrary(LibrarySort.Title).size == songs.size) }
    }

    @Test fun savedTagsRefreshTheIndexWithoutMutatingThePreviousLibrary() {
        val (first, second) = baselineSongs(2)
        val original = first.copy(mediaPath = "/fixtures/original.mp3")
        val library = IndexedLibrary(listOf(original, second))
        val edited = original.copy(title = "Edited", uri = Uri.parse("file:///fixtures/reindexed.mp3"))
        val refreshed = library.withSavedTags(edited)
        check(refreshed[0] === edited && refreshed[1] === second)
        check(refreshed.songsByUri() === refreshed.byUri)
        check(refreshed.byUri[edited.uri] === edited && original.uri !in refreshed.byUri)
        check(library.byUri[original.uri] === original)
        check(refreshed.withSavedTags(edited) === refreshed)
        check(refreshed.withSavedTags(second.copy(title = "No path")) === refreshed)
    }

    @Test fun libraryUriLookup() {
        for (count in requestedBaselineSizes()) {
            val songs = baselineSongs(count)
            val last = songs.last()
            report(count, "build_uri_map") { check(songs.songsByUri()[last.uri] === last) }
            val snapshot = IndexedLibrary(songs)
            report(count, "reuse_uri_map") { check(snapshot.songsByUri()[last.uri] === last) }
            val replacement = last.copy(title = "Revised")
            val refreshed = IndexedLibrary(listOf(replacement))
            check(refreshed.songsByUri()[last.uri] === replacement)
            check(snapshot.songsByUri()[last.uri] === last)
        }
    }

    @Test fun syntheticLibraryWork() {
        check(app.packageName == "com.rex.rexy.instrumented")
        val memory = Runtime.getRuntime()
        for (count in requestedBaselineSizes()) {
            report(count, "synthetic_create") { assertEquals(count, baselineSongs(count).size) }
            Runtime.getRuntime().gc()
            val heapBefore = memory.totalMemory() - memory.freeMemory()
            val songs = baselineSongs(count)
            // Include the lazy track identity strings used by search playback and restoration.
            songs.forEach { it.stableKey }
            memory.gc()
            val retainedHeap = memory.totalMemory() - memory.freeMemory() - heapBefore
            if (selectedMetrics == null || "memory" in selectedMetrics) {
                Log.i(BASELINE_TAG, "memory count=$count javaHeapDeltaKiB=${retainedHeap / 1024} processPssKiB=${Debug.getPss()}")
            }
            report(count, "search_narrow") {
                assertEquals(1, buildSearchMatches(songs, "Track 00000") {}.songs.size)
            }
            report(count, "search_broad") {
                assertEquals(count, buildSearchMatches(songs, "Track") {}.songs.size)
            }
            report(count, "title_sort") {
                assertEquals(count, songs.sortedForLibrary(LibrarySort.Title).size)
            }
            if (selectedMetrics?.any { it == "search_index" || it.startsWith("warm_search") } == true) {
                report(count, "search_index") { assertEquals(count, buildSearchIndex(songs) {}.library.size) }
                memory.gc()
                val heapWithoutIndex = memory.totalMemory() - memory.freeMemory()
                val index = buildSearchIndex(songs) {}
                memory.gc()
                val indexHeap = memory.totalMemory() - memory.freeMemory() - heapWithoutIndex
                Log.i(BASELINE_TAG, "index_memory count=$count javaHeapDeltaKiB=${indexHeap / 1024}")
                report(count, "warm_search_narrow") {
                    assertEquals(1, index.match("Track 00000") {}.songs.size)
                }
                report(count, "warm_search_broad") {
                    assertEquals(count, index.match("Track") {}.songs.size)
                }
            }
            report(count, "collection_group") {
                assertEquals(count / 10, buildLibraryGroups(songs).albums.size)
            }
            report(count, "search_queue_validation") {
                assertEquals(count, resolveSearchPlayback(songs, songs, songs.last())?.second?.size)
            }
            report(count, "queue_media_items") {
                assertEquals(count, buildPlaybackItems(songs, null, 0, ListeningStart.QUEUE_START).size)
            }
            val saved = SavedPlayback(songs.mapIndexed { index, song ->
                PlaybackQueueEntry(index, song.id.toString(), song.uri.toString(), song.title, song.artist, song.stableKey)
            }, count / 2, 1000)
            report(count, "queue_restore_in_memory") {
                val resolved = resolvePlaybackQueue(saved, songs) { true }
                assertEquals(count, resolved.queue.size)
                assertEquals(1000L, resolved.positionMs)
            }
        }
    }

    @Test fun ownedMediaStoreAndArtwork() = runBlocking<Unit>(Dispatchers.IO) {
        check(app.packageName == "com.rex.rexy.instrumented")
        check(!app.hasMusicReadPermission()) { "This benchmark reads only media owned by the isolated package." }
        check(MediaStore.VOLUME_EXTERNAL_PRIMARY in MediaStore.getExternalVolumeNames(app))
        val contents = instrumentation.context.assets.open("artwork/with-cover.mp3").use { it.readBytes() }
        val resolver = app.contentResolver
        val fixtures = mutableListOf<Uri>()
        val folder = "Music/RexyBaseline-${UUID.randomUUID()}/"
        try {
            repeat(100) { index ->
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, "Baseline-$index.mp3")
                    put(MediaStore.MediaColumns.MIME_TYPE, "audio/mpeg")
                    put(MediaStore.MediaColumns.RELATIVE_PATH, folder)
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                    put(MediaStore.Audio.Media.IS_MUSIC, 1)
                }
                val uri = requireNotNull(resolver.insert(MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values))
                fixtures += uri
                requireNotNull(resolver.openOutputStream(uri)).use { it.write(contents) }
                resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            }

            val ids = fixtures.mapTo(HashSet()) { ContentUris.parseId(it) }
            fun readFixtures(): List<LocalSong> = LocalSongReader.read(app).filter { it.id in ids }
            report(100, "mediastore_first_scan", samples = 1, warmups = 0) {
                assertEquals(100, readFixtures().size)
            }
            report(100, "mediastore_scan") { assertEquals(100, readFixtures().size) }
            report(100, "mediastore_generation_probe") { assertNotNull(libraryGeneration(app)) }

            val before = libraryGeneration(app)
            assertEquals(1, resolver.delete(fixtures.first(), null, null))
            fixtures.removeAt(0)
            report(100, "mediastore_after_one_removal", samples = 1, warmups = 0) {
                check(libraryGeneration(app) != before)
                assertEquals(99, readFixtures().size)
            }

            val sources = readFixtures().take(16).map { LocalArtworkReader.Source(it.uri, it.artworkRevision) }
            LocalArtworkReader.clear(app)
            suspend fun loadArtwork(metric: String) {
                val started = SystemClock.elapsedRealtimeNanos()
                sources.forEach { assertNotNull(LocalArtworkReader.load(app, it, 256)) }
                Log.i(BASELINE_TAG, "artwork name=$metric covers=${sources.size} totalMs=${elapsedMs(started)} " +
                    "bitmapCacheKiB=${LocalArtworkReader.cacheSizeBytes() / 1024} diskKiB=${LocalArtworkReader.diskSizeBytes(app) / 1024}")
            }
            loadArtwork("cold")
            loadArtwork("memory")
            LocalArtworkReader.trimMemory(android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL)
            loadArtwork("disk")
        } finally {
            fixtures.forEach { resolver.delete(it, null, null) }
            LocalArtworkReader.clear(app)
        }
    }

    private fun report(
        count: Int,
        metric: String,
        samples: Int = if (count >= 25_000) 3 else 7,
        warmups: Int = if (count >= 25_000) 1 else 2,
        block: () -> Unit
    ) {
        if (selectedMetrics != null && metric !in selectedMetrics) return
        repeat(warmups) { block() }
        val measurements = List(samples) {
            val started = SystemClock.elapsedRealtimeNanos()
            block()
            elapsedMs(started)
        }
        Log.i(BASELINE_TAG, "work count=$count name=$metric samplesMs=${measurements.joinToString(",")}")
    }
}

internal fun elapsedMs(started: Long): Double = (SystemClock.elapsedRealtimeNanos() - started) / 1_000_000.0
