package com.rex.rexy.data.metadata

import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.data.local.IndexedLibrary
import com.rex.rexy.data.local.SongKey
import com.rex.rexy.data.local.stableKey
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

internal class MusicMetadataRepository(
    private val dao: MusicMetadataDao,
    private val identify: suspend (MetadataQuery) -> MusicMetadata? = MusicBrainzClient()::identify,
    private val now: () -> Long = System::currentTimeMillis,
    private val client: MusicBrainzClient = MusicBrainzClient()
) {
    fun observeLibrary(library: Flow<List<LocalSong>?>): Flow<List<LocalSong>?> = combine(
        library,
        dao.observeMatches().distinctUntilChanged().map { rows -> rows.associateBy { it.songKey } }
            .catch { emit(emptyMap()) },
        dao.observeCorrections().distinctUntilChanged().map { rows -> rows.associateBy { it.originalKey } }
            .catch { emit(emptyMap()) }
    ) { songs, matches, corrections ->
        if (matches.isEmpty() && corrections.isEmpty()) songs else songs?.map { song ->
            val metadata = matches[song.metadataKey]?.metadata()
            val draft = corrections[song.stableKey]
            if (metadata == null && draft == null) song else song.copy(enrichedMetadata = metadata, correction = draft)
        }?.let(::IndexedLibrary)
    }.distinctUntilChanged().flowOn(Dispatchers.Default)

    suspend fun candidates(query: MetadataQuery): List<MusicBrainzRecording> = withContext(Dispatchers.IO) {
        require(knownTag(query.title, "unknown title") && query.title.length <= 200 &&
            query.artist != null && knownTag(query.artist, "unknown artist") && query.artist.length <= 200 &&
            query.durationMs in 1..21_600_000)
        val result = client.search(query)
        val title = SongKey.normalize(query.title)
        val artist = SongKey.normalize(query.artist)
        result.recordings.sortedWith(compareByDescending<MusicBrainzRecording> {
            SongKey.normalize(it.title) == title
        }.thenByDescending { SongKey.normalize(it.artist) == artist }
            .thenBy { kotlin.math.abs(it.durationMs - query.durationMs) })
    }

    suspend fun enrichWhenEnabled(
        songs: List<LocalSong>,
        enabled: Flow<Boolean>,
        beforeLookup: suspend () -> Unit = {}
    ) {
        enabled.distinctUntilChanged().collectLatest { allowed ->
            if (allowed && songs.isNotEmpty()) {
                beforeLookup()
                enrich(songs)
            }
        }
    }

    suspend fun enrich(songs: List<LocalSong>) = withContext(Dispatchers.IO) {
        val statuses = dao.statuses().associateBy { it.songKey }.toMutableMap()
        val job = currentCoroutineContext()
        val requests = songs.asSequence().mapNotNull { song ->
            job.ensureActive()
            val key = song.metadataKey
            if (statuses[key]?.recordingId != null) null
            else MetadataQuery.from(song)?.let { key to it }
        }.distinctBy { it.first }.toList()
        if (requests.isEmpty()) return@withContext
        while (true) {
            var nextRetry = Long.MAX_VALUE
            for ((key, query) in requests) {
                currentCoroutineContext().ensureActive()
                val cached = statuses[key]
                if (cached?.recordingId != null) continue
                if (cached != null && cached.retryAtMs > now()) {
                    nextRetry = minOf(nextRetry, cached.retryAtMs)
                    continue
                }
                // Pull one request at a time so leaving the app has no backlog to drain.
                var pause = 0L
                val entry = try {
                    val match = identify(query)
                    if (match != null) {
                        metadataDiagnostic(query, "matched ${match.recordingId}, album=${match.album}")
                        MusicMetadataEntry.matched(key, match)
                    } else MusicMetadataEntry.retry(key, now() + TimeUnit.DAYS.toMillis(14))
                } catch (error: CancellationException) {
                    throw error
                } catch (error: MusicBrainzBackoff) {
                    metadataDiagnostic(query, "rate limited, retry after ${error.delayMs} ms")
                    pause = error.delayMs
                    MusicMetadataEntry.retry(key, now() + pause)
                } catch (error: Exception) {
                    metadataDiagnostic(query, "temporary failure: ${error.javaClass.simpleName}: ${error.message}")
                    pause = TimeUnit.MINUTES.toMillis(1)
                    MusicMetadataEntry.retry(key, now() + TimeUnit.MINUTES.toMillis(15))
                }
                dao.save(entry)
                statuses[key] = MusicMetadataStatus(key, entry.recordingId, entry.retryAtMs)
                if (entry.recordingId == null) nextRetry = minOf(nextRetry, entry.retryAtMs)
                if (pause > 0) delay(pause)
            }
            if (nextRetry == Long.MAX_VALUE) break
            delay((nextRetry - now()).coerceAtLeast(1_000))
        }
    }
}
