package com.rex.rexy.data.local

import android.content.Context
import android.net.Uri
import android.util.Log
import kotlinx.coroutines.CompletableDeferred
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

    private val _favoriteUris = MutableStateFlow<Set<Uri>>(emptySet())
    val favoriteUris = _favoriteUris.asStateFlow()

    // These indexes belong to the same worker as the database.
    private var libraryByUri: Map<Uri, LocalSong> = emptyMap()
    private var libraryByKey: Map<String, List<LocalSong>> = emptyMap()

    private val _libraryReady = MutableStateFlow(false)
    val libraryReady = _libraryReady.asStateFlow()

    fun updateLibrary(context: Context, songs: List<LocalSong>) {
        val app = context.applicationContext
        worker.execute {
            try {
                libraryByUri = songs.associateBy { it.uri }
                libraryByKey = songs.groupBy { it.stableKey }
                val db = getDatabase(app)
                reconcileFavorites(db)
                publishHistory(db)
            } catch (error: Exception) {
                Log.e(TAG, "Could not refresh music collections", error)
            } finally {
                _libraryReady.value = true
            }
        }
    }

    private val _history =
        MutableStateFlow<List<LocalSong>>(emptyList())

    val history = _history.asStateFlow()

    // A backup must wait for previously queued writes and legacy imports.
    suspend fun prepareForBackup(context: Context) {
        val appContext = context.applicationContext
        val ready = CompletableDeferred<Unit>()
        worker.execute {
            try {
                getDatabase(appContext)
                ready.complete(Unit)
            } catch (e: Exception) {
                ready.completeExceptionally(e)
            }
        }
        ready.await()
    }

    suspend fun refreshAfterRestore(context: Context) {
        val appContext = context.applicationContext
        val ready = CompletableDeferred<Unit>()
        worker.execute {
            try {
                val db = getDatabase(appContext)
                reconcileFavorites(db)
                publishHistory(db)
                ready.complete(Unit)
            } catch (e: Exception) {
                ready.completeExceptionally(e)
            }
        }
        ready.await()
    }

    private fun resolveHistory(entry: MusicCollectionEntry): LocalSong? {
        val stored = entry.toLocalSong()
        val exact = libraryByKey[stored.stableKey]?.singleOrNull()
        if (entry.uri.startsWith("rexy://song/")) return exact
        val byUri = libraryByUri[stored.uri]?.takeIf {
            SongKey.normalize(it.title) == SongKey.normalize(stored.title) &&
                SongKey.normalize(it.artist) == SongKey.normalize(stored.artist) &&
                (stored.durationMs <= 0L || kotlin.math.abs(it.durationMs - stored.durationMs) <= 1000L)
        }
        return byUri ?: exact
    }

    private fun publishHistory(db: RexyDatabase) {
        // Never expose synthetic references or stale MediaStore URIs to playback.
        _history.value = db.collections().readCollection(HISTORY)
            .mapNotNull(::resolveHistory).distinctBy { it.stableKey }
    }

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

        // Copy old URI-based entries once, including entries whose files are
        // currently unavailable. Keep the old table as a recovery source.
        val favoriteDao = db.favorites()
        val migrationName = "favorites:stable-key-v1"
        db.runInTransaction(Runnable {
            if (dao.importCount(migrationName) == 0) {
                dao.readCollection(FAVORITES).forEach { entry ->
                    favoriteDao.insert(FavoriteEntry.fromSong(
                        entry.toLocalSong(), entry.sortOrder, legacy = true
                    ))
                }
                dao.markImported(LegacyImport(migrationName))
            }
        })
        database = db
        return db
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

    private fun isUnknownAlbum(album: String): Boolean =
        SongKey.normalize(album) in setOf("", "unknown album", "<unknown>")

    // Old Now Playing objects omitted album metadata. Repair those entries only
    // when the library contains exactly one matching identity. Never trust a
    // recycled MediaStore ID or pick between ambiguous versions of a song.
    private fun resolveLegacy(entry: FavoriteEntry): LocalSong? {
        val candidates = libraryByKey.values.mapNotNull { it.firstOrNull() }
            .filter { song ->
                SongKey.normalize(song.title) == SongKey.normalize(entry.title) &&
                    SongKey.normalize(song.artist) == SongKey.normalize(entry.artist) &&
                    (isUnknownAlbum(entry.album) ||
                        SongKey.normalize(song.album) == SongKey.normalize(entry.album)) &&
                    (entry.durationMs <= 0L ||
                        (song.durationMs + 500L) / 1000L ==
                        (entry.durationMs + 500L) / 1000L)
            }
        return candidates.singleOrNull()
    }

    private fun reconcileFavorites(db: RexyDatabase) {
        val dao = db.favorites()
        val current = dao.readAll()
        if (current.none { it.legacy }) {
            publishFavorites(db, current)
            return
        }
        db.runInTransaction(Runnable {
            val entries = dao.readAll().associateBy { it.songKey }.toMutableMap()
            entries.values.toList().filter { it.legacy }.forEach { original ->
                val old = entries[original.songKey]?.takeIf { it.legacy } ?: return@forEach
                val exact = libraryByKey[old.songKey]?.firstOrNull()
                val resolved = if (isUnknownAlbum(old.album) || old.durationMs <= 0L) {
                    resolveLegacy(old)
                } else exact
                if (resolved != null) {
                    val key = resolved.stableKey
                    val existing = entries[key]
                    val replacement = FavoriteEntry.fromSong(
                        resolved, maxOf(old.sortOrder, existing?.sortOrder ?: old.sortOrder)
                    )
                    if (old.songKey != key) {
                        dao.remove(old.songKey)
                        entries.remove(old.songKey)
                    }
                    dao.put(replacement)
                    entries[key] = replacement
                }
            }
        })
        publishFavorites(db)
    }

    private fun publishFavorites(db: RexyDatabase, entries: List<FavoriteEntry> = db.favorites().readAll()) {
        val matches = entries.mapNotNull { libraryByKey[it.songKey] }
        // A favorite identity may have multiple identical local copies. Show one
        // playable representative, but mark every copy as favorited.
        _favorites.value = matches.mapNotNull { it.firstOrNull() }
        _favoriteUris.value = buildSet { matches.forEach { copies -> copies.forEach { add(it.uri) } } }
    }

    fun toggleFavorite(context: Context, song: LocalSong) {
        submit(context) { db ->
            // Now Playing only has partial tags. Use the full library record.
            val canonical = libraryByUri[song.uri]?.takeIf {
                song.persistentKey == null || it.stableKey == song.stableKey
            } ?: return@submit
            val dao = db.favorites()
            val key = canonical.stableKey
            if (dao.readAll().any { it.songKey == key }) {
                dao.remove(key)
            } else {
                dao.put(FavoriteEntry.fromSong(canonical, dao.highestOrder() + 1L))
            }
            publishFavorites(db)
        }
    }

    fun recordHistory(
        context: Context,
        song: LocalSong
    ) {
        submit(context) { db ->
            val dao = db.collections()
            val canonical = libraryByUri[song.uri]?.takeIf {
                song.persistentKey == null || it.stableKey == song.stableKey
            } ?: song
            db.runInTransaction(Runnable {
                val entries = dao.readCollection(HISTORY)
                val matching = entries.filter {
                    it.uri == canonical.uri.toString() ||
                        (resolveHistory(it)?.stableKey ?: it.toLocalSong().stableKey) == canonical.stableKey
                }
                val destination = if (canonical.persistentKey != null) "rexy://song/${canonical.stableKey}" else canonical.uri.toString()
                if (matching.size == 1 && matching.first() == entries.firstOrNull() &&
                    matching.first().uri == destination) return@Runnable
                val next = dao.highestOrder(HISTORY) + 1L
                matching.forEach { dao.remove(HISTORY, it.uri) }
                dao.put(MusicCollectionEntry.fromSong(HISTORY, canonical, next).copy(uri = destination))
                dao.trim(HISTORY, MAX_HISTORY)
            })
            publishHistory(db)
        }
    }
}

