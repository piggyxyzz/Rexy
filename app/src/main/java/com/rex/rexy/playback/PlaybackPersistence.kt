package com.rex.rexy.playback

import android.content.Context
import android.util.Log
import com.rex.rexy.data.local.LegacyImport
import com.rex.rexy.data.local.PlaybackCheckpoint
import com.rex.rexy.data.local.PlaybackQueueEntry
import com.rex.rexy.data.local.RexyDatabase
import org.json.JSONArray
import java.util.concurrent.Callable
import java.util.concurrent.Executors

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
                }).also { committed = it }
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
                    // Only write positions whose records actually changed.
                    if (previous == null) {
                        dao.clearQueue()
                        if (snapshot.queue.isNotEmpty()) dao.putQueue(snapshot.queue)
                    } else if (previous.queue !== snapshot.queue &&
                        previous.queue != snapshot.queue
                    ) {
                        val changed = snapshot.queue.filterIndexed { index, entry ->
                            previous.queue.getOrNull(index) != entry
                        }
                        if (changed.isNotEmpty()) dao.putQueue(changed)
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
