package com.rex.rexy.data.lyrics

import android.content.Context
import android.util.Log
import com.rex.rexy.data.local.LegacyImport
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.data.local.LocalSongReader
import com.rex.rexy.data.local.LyricsTimingEntry
import com.rex.rexy.data.local.RexyDatabase
import com.rex.rexy.data.local.SongKey
import com.rex.rexy.data.local.stableKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

object LyricsTimingStore {
    private const val PREFS = "rexy_lyrics_timing"
    private const val IMPORT = "lyrics-timing:stable-key-v1"
    private val mutex = Mutex()

    // Old offsets contain only a URI. Match the current library once, retain
    // the original preferences, and never replay stale URI offsets after import.
    private fun migrate(context: Context, db: RexyDatabase) {
        if (db.collections().importCount(IMPORT) > 0) return
        val old = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).all
            .mapNotNull { (uri, value) -> (value as? Int)?.let { uri to it } }
            .toMap()
        val library = if (old.isEmpty()) emptyList() else LocalSongReader.read(context)
        if (old.isNotEmpty() && library.isEmpty()) return
        val byUri = library.associateBy { it.uri.toString() }
        db.runInTransaction(Runnable {
            if (db.collections().importCount(IMPORT) > 0) return@Runnable
            // Deterministic order if duplicate local files represent one song.
            old.toSortedMap().forEach { (uri, offset) ->
                val song = byUri[uri] ?: return@forEach
                db.lyricsTiming().insert(LyricsTimingEntry(song.stableKey, offset.coerceIn(-5000, 5000)))
            }
            db.collections().markImported(LegacyImport(IMPORT))
        })
        val unmatched = old.keys.count { it !in byUri }
        if (unmatched > 0) Log.w("RexyLyricsTiming", "$unmatched legacy offsets could not be matched; original preferences retained")
    }

    suspend fun prepare(context: Context) = withContext(Dispatchers.IO) {
        mutex.withLock { migrate(context.applicationContext, RexyDatabase.create(context)) }
    }

    private fun canonical(context: Context, song: LocalSong): LocalSong? {
        val current = LocalSongReader.readById(context, song.id) ?: return null
        return current.takeIf {
            it.uri == song.uri &&
                SongKey.normalize(it.title) == SongKey.normalize(song.title) &&
                SongKey.normalize(it.artist) == SongKey.normalize(song.artist) &&
                (song.durationMs <= 0L || kotlin.math.abs(it.durationMs - song.durationMs) <= 1000L)
        }
    }

    suspend fun load(context: Context, song: LocalSong): LyricsTimingEntry? = withContext(Dispatchers.IO) {
        mutex.withLock {
            val db = RexyDatabase.create(context)
            migrate(context, db)
            val key = canonical(context, song)?.stableKey ?: return@withLock null
            db.lyricsTiming().find(key)
        }
    }

    suspend fun save(context: Context, song: LocalSong, offsetMs: Int) =
        update(context, song) { it.copy(offsetMs = offsetMs.coerceIn(-5000, 5000)) }

    internal suspend fun saveCalibration(context: Context, song: LocalSong, calibration: LyricsCalibration?) =
        update(context, song) { it.copy(calibration = calibration) }

    private suspend fun update(
        context: Context,
        song: LocalSong,
        change: (LyricsTimingEntry) -> LyricsTimingEntry
    ) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val db = RexyDatabase.create(context)
            migrate(context, db)
            val key = canonical(context, song)?.stableKey
                ?: error("Song unavailable for timing adjustment")
            // Store zero explicitly: reset must survive migration and backup.
            db.runInTransaction(Runnable {
                val dao = db.lyricsTiming()
                dao.put(change(dao.find(key) ?: LyricsTimingEntry(key, 0)))
            })
        }
    }
}
