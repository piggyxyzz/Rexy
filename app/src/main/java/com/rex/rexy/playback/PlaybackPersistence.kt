package com.rex.rexy.playback

import android.content.Context
import android.util.Log
import com.rex.rexy.data.local.LegacyImport
import com.rex.rexy.data.local.LocalSongReader
import com.rex.rexy.data.local.stableKey
import com.rex.rexy.data.local.PlaybackCheckpoint
import com.rex.rexy.data.local.PlaybackQueueEntry
import com.rex.rexy.data.local.RexyDatabase
import org.json.JSONArray
import java.util.concurrent.Callable
import java.util.concurrent.Executors

internal const val PLAYBACK_SONG_KEY = "rexy.playback.songKey"

internal data class SavedPlayback(
    val queue: List<PlaybackQueueEntry>,
    val currentIndex: Int,
    val positionMs: Long
) {
    companion object {
        val Empty = SavedPlayback(emptyList(), -1, 0L)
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

    fun load(context: Context, onLoaded: (SavedPlayback?) -> Unit) {
        val app = context.applicationContext
        worker.execute {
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
                    val tracked = saved.queue.filter { it.songKey != null }
                    if (tracked.isEmpty()) saved else {
                        val library = try {
                            LocalSongReader.read(app).groupBy { it.stableKey }
                        } catch (_: SecurityException) {
                            emptyMap()
                        }
                        saved.copy(queue = saved.queue.map { entry ->
                            val key = entry.songKey ?: return@map entry
                            val song = library[key]?.singleOrNull() ?: return@map entry.copy(uri = "rexy://song/$key")
                            entry.copy(mediaId = song.id.toString(), uri = song.uri.toString(),
                                title = song.title, artist = song.artist)
                        })
                    }
                }
            } catch (e: Exception) {
                committed = null
                Log.e(TAG, "Unable to restore playback", e)
                null
            }
            onLoaded(result)
        }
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
                            val annotated = dao.readQueue().filter { it.songKey != null }
                                .associateBy { Triple(it.uri, it.title, it.artist) }
                            dao.putQueue(changed.map { entry ->
                                if (entry.songKey != null) entry else {
                                    val key = annotated[Triple(entry.uri, entry.title, entry.artist)]?.songKey
                                    entry.copy(songKey = key)
                                }
                            })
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
