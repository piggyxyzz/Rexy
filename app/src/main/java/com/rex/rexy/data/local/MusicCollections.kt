
package com.rex.rexy.data.local

import android.content.Context
import android.net.Uri
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONException
import java.util.concurrent.Executors

internal object MusicCollections {

    private const val FAVORITES = "favorites"
    private const val HISTORY = "history"
    private const val MAX_HISTORY = 20
    private const val TAG = "RexyCollections"

    // Serialize database operations on one background worker.
    private val worker = Executors.newSingleThreadExecutor()

    // Accessed exclusively by the background worker.
    private var database: RexyDatabase? = null

    private val _favorites =
        MutableStateFlow<List<LocalSong>>(emptyList())

    val favorites = _favorites.asStateFlow()

    private val _history =
        MutableStateFlow<List<LocalSong>>(emptyList())

    val history = _history.asStateFlow()

    fun initialize(context: Context) {
        submit(context) { }
    }

    private fun submit(
        context: Context,
        action: (RexyDatabase) -> Unit
    ) {
        val appContext = context.applicationContext

        worker.execute {
            try {
                action(getDatabase(appContext))
            } catch (e: Exception) {
                Log.e(TAG, "Collection operation failed", e)
            }
        }
    }

    private fun getDatabase(
        context: Context
    ): RexyDatabase {
        database?.let { return it }

        val db = RexyDatabase.create(context)

        try {
            importLegacy(
                context = context,
                db = db,
                collection = FAVORITES,
                preferencesName = "rexy_favorites",
                key = "saved_songs"
            )

            importLegacy(
                context = context,
                db = db,
                collection = HISTORY,
                preferencesName = "rexy_listening_history",
                key = "recent_songs",
                limit = MAX_HISTORY
            )

            val dao = db.collections()

            _favorites.value = dao
                .readCollection(FAVORITES)
                .map { it.toLocalSong() }

            _history.value = dao
                .readCollection(HISTORY)
                .map { it.toLocalSong() }

            database = db
            return db

        } catch (e: Exception) {
            db.close()
            throw e
        }
    }

    private fun importLegacy(
        context: Context,
        db: RexyDatabase,
        collection: String,
        preferencesName: String,
        key: String,
        limit: Int = Int.MAX_VALUE
    ) {
        val dao = db.collections()
        val importName = "$preferencesName:$key"

        if (dao.importCount(importName) > 0) return

        val preferences = context.getSharedPreferences(
            preferencesName,
            Context.MODE_PRIVATE
        )

        val raw = preferences.getString(key, "[]") ?: "[]"

        val array = try {
            JSONArray(raw)
        } catch (e: JSONException) {
            // Keep the original data available for recovery.
            Log.e(TAG, "Could not import $collection", e)
            return
        }

        val entries = mutableListOf<MusicCollectionEntry>()
        val seenUris = HashSet<String>()

        for (index in 0 until array.length()) {

            if (entries.size >= limit) break

            val item = array.optJSONObject(index) ?: continue
            val uri = item.optString("uri")

            if (uri.isBlank() || !seenUris.add(uri)) {
                continue
            }

            val song = LocalSong(
                id = item.optLong("id"),
                title = item.optString(
                    "title", "Unknown title"
                ),
                artist = item.optString(
                    "artist", "Unknown artist"
                ),
                durationMs = item.optLong("durationMs"),
                uri = Uri.parse(uri),
                album = item.optString(
                    "album", "Unknown album"
                ),
                albumId = item.optLong("albumId")
            )

            entries.add(
                MusicCollectionEntry.fromSong(
                    collection = collection,
                    song = song,
                    sortOrder = array.length().toLong() - index
                )
            )
        }

        // Import records and migration marker atomically.
        db.runInTransaction(Runnable {
            dao.importEntries(entries)

            if (collection == HISTORY) {
                dao.trim(HISTORY, MAX_HISTORY)
            }

            dao.markImported(LegacyImport(importName))
        })

        Log.i(TAG, "Imported ${entries.size} $collection entries")

        // Deliberately retain the old preferences as a backup.
    }

    fun toggleFavorite(
        context: Context,
        song: LocalSong
    ) {
        submit(context) { db ->
            val dao = db.collections()
            val current = _favorites.value

            if (current.any { it.uri == song.uri }) {

                dao.remove(
                    FAVORITES,
                    song.uri.toString()
                )

                _favorites.value = current.filterNot {
                    it.uri == song.uri
                }

            } else {

                dao.put(
                    MusicCollectionEntry.fromSong(
                        collection = FAVORITES,
                        song = song,
                        sortOrder =
                            dao.highestOrder(FAVORITES) + 1L
                    )
                )

                _favorites.value = listOf(song) + current
            }
        }
    }

    fun recordHistory(
        context: Context,
        song: LocalSong
    ) {
        submit(context) { db ->
            val dao = db.collections()
            val current = _history.value

            val updated = (
                    listOf(song) +
                            current.filterNot { it.uri == song.uri }
                    ).take(MAX_HISTORY)

            if (updated == current) return@submit

            db.runInTransaction(Runnable {
                dao.put(
                    MusicCollectionEntry.fromSong(
                        collection = HISTORY,
                        song = song,
                        sortOrder =
                            dao.highestOrder(HISTORY) + 1L
                    )
                )

                dao.trim(HISTORY, MAX_HISTORY)
            })

            _history.value = updated
        }
    }
}
