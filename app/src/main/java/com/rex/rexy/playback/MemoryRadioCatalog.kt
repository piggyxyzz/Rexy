package com.rex.rexy.playback

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.media.MediaMetadataRetriever
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.data.local.LocalSongReader
import com.rex.rexy.data.local.SongFileIdentities
import com.rex.rexy.data.local.SongMemory
import com.rex.rexy.data.local.SongMemoryStore
import com.rex.rexy.data.local.hasMusicReadPermission
import com.rex.rexy.data.local.indexStamp
import com.rex.rexy.data.local.stableKey
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal data class PlayableMemory(
    val memory: SongMemory,
    val song: LocalSong,
    val segment: MemorySegment,
    val sourceStamp: String?
)

internal data class MemoryCatalogSnapshot(
    val savedCount: Int,
    val moments: List<PlayableMemory>
)

internal class MemoryRadioCatalog private constructor(private val context: Context) {
    companion object {
        private var instance: MemoryRadioCatalog? = null

        @Synchronized
        fun get(context: Context): MemoryRadioCatalog =
            instance ?: MemoryRadioCatalog(context.applicationContext).also { instance = it }
    }

    private val lock = Mutex()
    private var libraryRevision: Any? = null
    private var songsByKey = emptyMap<String, List<LocalSong>>()
    private data class ValidatedAudio(val duration: Long, val stamp: String?)
    private val audio = mutableMapOf<String, ValidatedAudio?>()

    private val revisions = merge(mediaChanges(), SongFileIdentities.libraryChanges).map { Any() }
        .shareIn(
            CoroutineScope(SupervisorJob() + Dispatchers.IO),
            SharingStarted.WhileSubscribed(stopTimeoutMillis = 30_000, replayExpirationMillis = 0),
            replay = 1
        )

    fun observe() = combine(SongMemoryStore.observeTimestamped(context).distinctUntilChanged(), revisions) { memories, revision ->
        resolve(memories, revision)
    }.flowOn(Dispatchers.IO)

    // Read the current rows before launch, since the Discover projection can still be processing an edit.
    suspend fun forPlayback(orderedIds: List<String>?): List<PlayableMemory> = withContext(Dispatchers.IO) {
        val revision = revisions.first()
        val saved = SongMemoryStore.timestamped(context)
        val ordered = if (orderedIds == null) saved else {
            val byId = saved.associateBy(SongMemory::id)
            orderedIds.distinct().mapNotNull(byId::get)
        }
        resolve(ordered, revision).moments
    }

    private suspend fun resolve(memories: List<SongMemory>, revision: Any): MemoryCatalogSnapshot = lock.withLock {
        if (!context.hasMusicReadPermission()) {
            libraryRevision = null
            songsByKey = emptyMap()
            audio.clear()
            return@withLock MemoryCatalogSnapshot(memories.size, emptyList())
        }
        if (memories.isEmpty()) {
            return@withLock MemoryCatalogSnapshot(memories.size, emptyList())
        }
        val latestRevision = revisions.replayCache.lastOrNull() ?: revision
        if (libraryRevision !== latestRevision) {
            songsByKey = QueueStartupProfile.measure("memory_catalog_index") {
                LocalSongReader.read(context).groupBy(LocalSong::stableKey)
            }
            audio.clear()
            libraryRevision = latestRevision
        }
        val coroutine = currentCoroutineContext()
        val playable = QueueStartupProfile.measure("memory_catalog_resolve", memories.size) {
            memories.mapNotNull { memory ->
                coroutine.ensureActive()
                val song = songsByKey[memory.songKey]?.singleOrNull() ?: return@mapNotNull null
                val validated = if (audio.containsKey(memory.songKey)) audio[memory.songKey] else {
                    val stamp = song.indexStamp()
                    playableDuration(song)?.let { ValidatedAudio(it, stamp) }.also { audio[memory.songKey] = it }
                } ?: return@mapNotNull null
                resolveMemory(memory, song, validated.duration, validated.stamp)
            }
        }
        MemoryCatalogSnapshot(memories.size, playable)
    }

    private fun mediaChanges() = callbackFlow {
        val observer = object : ContentObserver(null) {
            override fun onChange(selfChange: Boolean) { trySend(Unit) }
        }
        val observing = try {
            context.contentResolver.registerContentObserver(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, true, observer)
            true
        } catch (_: SecurityException) {
            false
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) { trySend(Unit) }
        }
        ContextCompat.registerReceiver(context, receiver, IntentFilter().apply {
            addAction(Intent.ACTION_MEDIA_MOUNTED)
            addAction(Intent.ACTION_MEDIA_UNMOUNTED)
            addAction(Intent.ACTION_MEDIA_EJECT)
            addAction(Intent.ACTION_MEDIA_SCANNER_FINISHED)
            addDataScheme("file")
        }, ContextCompat.RECEIVER_EXPORTED)
        trySend(Unit)
        awaitClose {
            if (observing) context.contentResolver.unregisterContentObserver(observer)
            context.unregisterReceiver(receiver)
        }
    }.conflate()

    private fun playableDuration(song: LocalSong): Long? = try {
        context.contentResolver.openFileDescriptor(song.uri, "r")?.use { file ->
            val reader = MediaMetadataRetriever()
            try {
                reader.setDataSource(file.fileDescriptor)
                reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
                    ?.takeIf { it > 0 && (song.durationMs <= 0 || kotlin.math.abs(song.durationMs - it) <= 1000) }
            } finally {
                reader.release()
            }
        }
    } catch (_: RuntimeException) {
        null
    } catch (_: IOException) {
        null
    }
}

internal fun resolveMemory(
    memory: SongMemory,
    song: LocalSong,
    duration: Long,
    sourceStamp: String? = null
): PlayableMemory? {
    val timestamp = memory.playbackPositionMs ?: return null
    if (memory.durationMs > 0 && kotlin.math.abs(memory.durationMs - duration) > 1000) return null
    val range = memoryBounds(timestamp, duration) ?: return null
    return PlayableMemory(
        memory,
        song.copy(durationMs = duration, persistentKey = memory.songKey),
        MemorySegment(memory.id, memory.songKey, range.first, range.last, memory.text.take(256)),
        sourceStamp
    )
}
