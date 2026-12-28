package com.rex.rexy.playback

import android.content.Context
import android.os.Bundle
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import com.rex.rexy.data.local.indexStamp
import com.rex.rexy.data.local.hasMusicReadPermission
import java.io.IOException
import androidx.media3.common.MediaItem
import com.rex.rexy.data.local.ListeningStart
import com.rex.rexy.data.local.LocalSongReader
import com.rex.rexy.data.local.stableKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

private const val MEMORY_ID = "rexy.memory.id"
private const val SOURCE_ID = "rexy.memory.sourceId"
private const val START = "rexy.memory.start"
private const val END = "rexy.memory.end"
internal const val DEFAULT_MEMORY_RADIO_ID = "memory-radio:your-moments"

data class MemorySegment(
    val memoryId: String,
    val songKey: String,
    val startMs: Long,
    val endMs: Long,
    val note: String
) {
    val durationMs get() = endMs - startMs
    fun songPosition(relativeMs: Long) = startMs + relativeMs.coerceIn(0L, durationMs)
    fun segmentPosition(songMs: Long) = songMs.coerceIn(startMs, endMs) - startMs
}

internal fun memoryBounds(timestamp: Long, duration: Long): LongRange? {
    if (duration <= 0 || timestamp !in 0L..duration) return null
    return (timestamp - 5000L).coerceAtLeast(0L)..(timestamp + minOf(10000L, duration - timestamp))
}

internal val MediaItem.isMemorySegment get() = mediaMetadata.extras?.containsKey(MEMORY_ID) == true
internal val MediaItem.sourceSongId get() = mediaId.toLongOrNull()
    ?: mediaMetadata.extras?.takeIf { it.containsKey(SOURCE_ID) }?.getLong(SOURCE_ID)

internal fun MediaItem.memorySegment(): MemorySegment? {
    val extras = mediaMetadata.extras ?: return null
    val id = extras.getString(MEMORY_ID) ?: return null
    return MemorySegment(id, extras.getString(PLAYBACK_SONG_KEY) ?: return null,
        extras.getLong(START), extras.getLong(END), note = "")
}

@androidx.annotation.OptIn(UnstableApi::class)
internal suspend fun memoryRadioSources(
    context: Context,
    collectionId: String,
    moments: List<PlayableMemory>
): List<MediaSource> = withContext(Dispatchers.IO) {
    val expected = moments.associateBy { it.song.uri }
    // A later segment may be opened long after the initial scan. Validate on the Media3 loader.
    val factory = DefaultMediaSourceFactory(ResolvingDataSource.Factory(DefaultDataSource.Factory(context)) { spec ->
        val entry = expected[spec.uri] ?: throw IOException("Unknown Memory Radio source")
        val song = entry.song
        val current = try {
            LocalSongReader.readById(context, song.id)
        } catch (error: RuntimeException) {
            throw IOException("Memory Radio source unavailable", error)
        }
        if (!context.hasMusicReadPermission() || current?.uri != song.uri || current.stableKey != song.stableKey ||
            current.artworkRevision != song.artworkRevision || current.indexStamp() != entry.sourceStamp
        ) throw IOException("Memory Radio source changed")
        spec
    })
    QueueStartupProfile.measure("memory_source_creation", moments.size) {
        buildPlaybackItems(moments.map { it.song }, collectionId, 0, ListeningStart.QUEUE_START) { ensureActive() }
            .mapIndexed { index, item ->
                ensureActive()
                val (_, song, segment) = moments[index]
                val extras = Bundle(item.mediaMetadata.extras).apply {
                    putString(MEMORY_ID, segment.memoryId)
                    putString(PLAYBACK_QUEUE_ENTRY_ID, segment.memoryId)
                    putLong(SOURCE_ID, song.id)
                    putLong(START, segment.startMs)
                    putLong(END, segment.endMs)
                }
                val clipped = item.buildUpon().setMediaId("memory:" + segment.memoryId)
                    .setMediaMetadata(item.mediaMetadata.buildUpon().setExtras(extras).build())
                    .setClippingConfiguration(MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(segment.startMs).setEndPositionMs(segment.endMs).build())
                    .build()
                factory.createMediaSource(clipped)
            }
    }
}
