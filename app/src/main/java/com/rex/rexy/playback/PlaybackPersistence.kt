package com.rex.rexy.playback

import android.content.Context
import android.util.Log
import android.net.Uri
import com.rex.rexy.data.local.LegacyImport
import com.rex.rexy.data.local.LocalSongReader
import com.rex.rexy.data.local.ListeningSong
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.data.local.SongKey
import com.rex.rexy.data.local.stableKey
import com.rex.rexy.data.local.PlaybackCheckpoint
import com.rex.rexy.data.local.PlaybackQueueEntry
import com.rex.rexy.data.local.RexyDatabase
import com.rex.rexy.data.local.hasMusicReadPermission
import org.json.JSONArray
import java.util.concurrent.Callable
import java.util.concurrent.Executors

internal const val PLAYBACK_SONG_KEY = "rexy.playback.songKey"
internal const val PLAYBACK_SONG_URI = "rexy.playback.songUri"

internal data class SavedPlayback(
    val queue: List<PlaybackQueueEntry>,
    val currentIndex: Int,
    val positionMs: Long,
    val listeningSongs: Map<Int, ListeningSong> = emptyMap()
) {
    companion object {
        val Empty = SavedPlayback(emptyList(), -1, 0L)
    }
}

internal data class PlaybackLoadResult(
    val snapshot: SavedPlayback?,
    val waitingForMusicAccess: Boolean = false
)

// Confined to the player's application thread.
internal class PlaybackRestoration {
    private enum class State { Waiting, Loading, Finished }

    private var state = State.Waiting
    val pending: Boolean get() = state != State.Finished
    val waiting: Boolean get() = state == State.Waiting

    fun start(hasMusicAccess: Boolean): Boolean {
        if (!waiting || !hasMusicAccess) return false
        state = State.Loading
        return true
    }

    fun complete(waitingForMusicAccess: Boolean): Boolean {
        if (state != State.Loading) return false
        state = if (waitingForMusicAccess) State.Waiting else State.Finished
        return !waitingForMusicAccess
    }

    fun supersede() {
        state = State.Finished
    }
}

/** All database reads, legacy parsing and writes happen on one worker. */
internal object PlaybackPersistence {
    private const val TAG = "RexyPlaybackStore"
    private const val PREFS = "rexy_playback_state"
    private const val IMPORT_KEY = "rexy_playback_state:queue"
    private val worker = Executors.newSingleThreadExecutor()

    // Only accessed on the worker. A failed write never advances this cache.
    private var committed: SavedPlayback? = null

    fun load(context: Context, onLoaded: (PlaybackLoadResult) -> Unit) {
        val app = context.applicationContext
        worker.execute {
            if (!app.hasMusicReadPermission()) {
                onLoaded(PlaybackLoadResult(null, waitingForMusicAccess = true))
                return@execute
            }
            val result = try {
                val db = RexyDatabase.create(app)
                importLegacy(app, db)
                db.runInTransaction(Callable {
                    val dao = db.playback()
                    val queue = dao.readQueue()
                    val checkpoint = dao.readCheckpoint()
                    if (queue.isEmpty()) {
                        SavedPlayback.Empty
                    } else {
                        SavedPlayback(
                            queue,
                            (checkpoint?.currentIndex ?: 0)
                                .coerceIn(0, queue.lastIndex),
                            (checkpoint?.positionMs ?: 0L).coerceAtLeast(0L)
                        )
                    }
                }).also { committed = it }.let { saved ->
                    if (saved.queue.isEmpty()) saved else resolveRestoredSongs(app, saved)
                }
            } catch (e: Exception) {
                committed = null
                Log.e(TAG, "Unable to restore playback", e)
                null
            }
            onLoaded(if (result?.queue?.isEmpty() == true || app.hasMusicReadPermission()) {
                PlaybackLoadResult(result)
            } else {
                PlaybackLoadResult(null, waitingForMusicAccess = true)
            })
        }
    }

    private fun resolveRestoredSongs(app: Context, saved: SavedPlayback): SavedPlayback? {
        val library = LocalSongReader.read(app)
        val readable = mutableMapOf<Uri, Boolean>()
        val restored = resolvePlaybackQueue(saved, library) { song ->
            readable.getOrPut(song.uri) {
                try {
                    app.contentResolver.openFileDescriptor(song.uri, "r")?.use { true } ?: false
                } catch (_: java.io.IOException) {
                    false
                }
            }
        }
        // Keep the checkpoint when the whole library is temporarily unavailable.
        return restored.takeIf { it.queue.isNotEmpty() }
    }

    fun save(context: Context, snapshot: SavedPlayback) {
        val app = context.applicationContext
        worker.execute {
            try {
                val previous = committed
                if (previous == snapshot) return@execute

                val db = RexyDatabase.create(app)
                val dao = db.playback()
                db.runInTransaction(Runnable {
                    if (previous == null) {
                        dao.clearQueue()
                        if (snapshot.queue.isNotEmpty()) dao.putQueue(snapshot.queue)
                    } else if (previous.queue !== snapshot.queue &&
                        previous.queue != snapshot.queue
                    ) {
                        val changed = snapshot.queue.filterIndexed { index, entry ->
                            previous.queue.getOrNull(index) != entry
                        }
                        if (changed.isNotEmpty()) {
                            dao.putQueue(changed)
                        }
                        if (snapshot.queue.size < previous.queue.size) {
                            dao.removeTail(snapshot.queue.size)
                        }
                    }
                    dao.putCheckpoint(
                        PlaybackCheckpoint(
                            currentIndex = snapshot.currentIndex,
                            positionMs = snapshot.positionMs
                        )
                    )
                    // A new explicit queue supersedes any unreadable legacy data.
                    if (previous == null) {
                        db.collections().markImported(LegacyImport(IMPORT_KEY))
                    }
                })
                committed = snapshot
            } catch (e: Exception) {
                Log.e(TAG, "Unable to save playback", e)
            }
        }
    }

    private fun importLegacy(context: Context, db: RexyDatabase) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        db.runInTransaction(Runnable {
            val collections = db.collections()
            if (collections.importCount(IMPORT_KEY) > 0) return@Runnable

            val raw = prefs.getString("queue", null)
            val dao = db.playback()
            val queue = mutableListOf<PlaybackQueueEntry>()
            val originalIndices = mutableListOf<Int>()
            if (raw != null) {
                // If parsing fails, roll back. Keep the original preferences.
                val array = JSONArray(raw)
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    val id = item.optString("id")
                    val uri = item.optString("uri")
                    if (id.toLongOrNull() == null || uri.isBlank()) continue
                    originalIndices.add(i)
                    queue.add(
                        PlaybackQueueEntry(
                            queueIndex = queue.size,
                            mediaId = id,
                            uri = uri,
                            title = item.optString("title"),
                            artist = item.optString("artist")
                        )
                    )
                }
            }

            val oldIndex = prefs.getInt("index", 0).coerceAtLeast(0)
            val exactIndex = originalIndices.indexOf(oldIndex)
            val index = if (queue.isEmpty()) -1 else if (exactIndex >= 0) {
                exactIndex
            } else {
                originalIndices.indexOfFirst { it >= oldIndex }
                    .takeIf { it >= 0 } ?: queue.lastIndex
            }
            // If the previous track is invalid, don't seek into a different song.
            val position = if (exactIndex >= 0) {
                prefs.getLong("positionMs", 0L).coerceAtLeast(0L)
            } else 0L

            dao.clearQueue()
            if (queue.isNotEmpty()) dao.putQueue(queue)
            dao.putCheckpoint(
                PlaybackCheckpoint(currentIndex = index, positionMs = position)
            )
            collections.markImported(LegacyImport(IMPORT_KEY))
            Log.i(TAG, "Imported ${queue.size} playback queue entries")
        })
    }
}

internal fun resolvePlaybackQueue(
    saved: SavedPlayback,
    library: List<LocalSong>,
    isReadable: (LocalSong) -> Boolean
): SavedPlayback {
    val byKey = library.groupBy { it.stableKey }
    val byUri = library.associateBy { it.uri.toString() }
    val resolved = saved.queue.mapIndexedNotNull { index, entry ->
        val atUri = byUri[entry.uri]
        val song = if (entry.songKey != null) {
            atUri?.takeIf { it.stableKey == entry.songKey && isReadable(it) }
                ?: byKey[entry.songKey]?.singleOrNull()?.takeIf(isReadable)
        } else {
            // Pre-key checkpoints contain only URI, title and artist.
            atUri?.takeIf {
                SongKey.normalize(it.title) == SongKey.normalize(entry.title) &&
                    SongKey.normalize(it.artist) == SongKey.normalize(entry.artist) && isReadable(it)
            }
        } ?: return@mapIndexedNotNull null
        index to song
    }
    if (resolved.isEmpty()) return SavedPlayback.Empty
    val current = resolved.indexOfFirst { it.first >= saved.currentIndex }
        .takeIf { it >= 0 } ?: resolved.lastIndex
    val position = if (resolved[current].first == saved.currentIndex) {
        saved.positionMs.coerceIn(0L, resolved[current].second.durationMs.takeIf { it > 0L } ?: Long.MAX_VALUE)
    } else 0L
    return SavedPlayback(
        queue = resolved.mapIndexed { index, (_, song) ->
            PlaybackQueueEntry(index, song.id.toString(), song.uri.toString(), song.title,
                song.artist, song.stableKey)
        },
        currentIndex = current,
        positionMs = position,
        listeningSongs = resolved.mapIndexed { index, (_, song) -> index to ListeningSong(song) }.toMap()
    )
}
