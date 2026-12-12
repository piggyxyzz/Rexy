package com.rex.rexy.data.metadata

import com.rex.rexy.data.local.LocalSong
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
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

internal class MusicMetadataRepository(
    private val dao: MusicMetadataDao,
    private val identify: suspend (MetadataQuery) -> MusicMetadata? = MusicBrainzClient()::identify,
    private val now: () -> Long = System::currentTimeMillis
) {
    fun observeLibrary(library: Flow<List<LocalSong>?>): Flow<List<LocalSong>?> = combine(
        library,
        dao.observeMatches().distinctUntilChanged().map { rows -> rows.associate { it.songKey to it.metadata() } }
            .catch { emit(emptyMap()) }
    ) { songs, metadata ->
        if (metadata.isEmpty()) songs else songs?.map { song ->
            val match = metadata[song.stableKey]
            if (match == null) song else song.copy(enrichedMetadata = match)
        }
    }.distinctUntilChanged().flowOn(Dispatchers.Default)

    suspend fun enrich(songs: List<LocalSong>) = withContext(Dispatchers.IO) {
        val statuses = dao.statuses().associateBy { it.songKey }.toMutableMap()
        val job = currentCoroutineContext()
        val requests = songs.asSequence().mapNotNull { song ->
            job.ensureActive()
            val key = song.stableKey
            if (statuses[key]?.recordingId != null) null else MetadataQuery.from(song)?.let { key to it }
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
