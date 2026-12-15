package com.rex.rexy.data.backup

import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import android.util.JsonWriter
import com.rex.rexy.data.local.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.concurrent.Callable
import kotlin.coroutines.coroutineContext

/** Standalone exports outside the Rexy restore format. */
object RexyOpenExporter {
    data class PlaylistChoice(val token: String, val name: String, val count: Int)
    data class Result(val records: Int, val skipped: Int, val bytes: Long)
    private data class TrackRef(val key: String, val title: String, val artist: String, val duration: Long)
    private const val FAVORITES = "favorites"
    private const val PLAYLIST_PREFIX = "playlist:"

    suspend fun playlists(context: Context): List<PlaylistChoice> = withContext(Dispatchers.IO) {
        MusicCollections.prepareForBackup(context)
        val db = RexyDatabase.create(context)
        db.runInTransaction(Callable {
            val dao = db.playlists()
            val counts = dao.readAllTracksForBackup().groupingBy { it.playlistId }.eachCount()
            listOf(PlaylistChoice(FAVORITES, "Favorites", db.favorites().readAll().size)) +
                dao.readAllForBackup().map { PlaylistChoice(PLAYLIST_PREFIX + it.id, it.name, counts[it.id] ?: 0) }
        })
    }

    fun playlistName(choice: PlaylistChoice): String {
        val safe = choice.name.map { ch ->
            if (ch.isISOControl() || ch in "\\/:*?\"<>|") '_' else ch
        }.joinToString("").trim().trim('.').take(100).ifBlank { "Playlist" }
        return "$safe.m3u8"
    }

    suspend fun exportPlaylist(context: Context, token: String, destination: Uri): Result = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        MusicCollections.prepareForBackup(app)
        val db = RexyDatabase.create(app)
        val refs = db.runInTransaction(Callable {
            if (token == FAVORITES) db.favorites().readAll().map {
                TrackRef(it.songKey, it.title, it.artist, it.durationMs)
            } else {
                require(token.startsWith(PLAYLIST_PREFIX)) { "Invalid playlist." }
                val id = token.removePrefix(PLAYLIST_PREFIX)
                val dao = db.playlists()
                check(dao.find(id) != null) { "This playlist no longer exists." }
                dao.readAllTracksForBackup().filter { it.playlistId == id }.map {
                    TrackRef(it.songKey, it.title, it.artist, it.durationMs)
                }
            }
        })
        val library = if (refs.isEmpty()) emptyMap() else LocalSongReader.read(app).groupBy { it.stableKey }
        val paths = if (refs.isEmpty()) emptyMap() else readPaths(app)
        val temp = File.createTempFile("rexy-playlist-", ".m3u8", app.cacheDir)
        try {
            var written = 0
            temp.bufferedWriter(Charsets.UTF_8).use { writer ->
                writer.write("#EXTM3U\n")
                for (ref in refs) {
                    coroutineContext.ensureActive()
                    // Prefer an actual path, never a Rexy stable key or private content URI.
                    val path = library[ref.key].orEmpty().firstNotNullOfOrNull { paths[it.id] } ?: continue
                    val seconds = if (ref.duration > 0) ref.duration / 1000L else -1L
                    writer.write("#EXTINF:$seconds,${oneLine(ref.artist)} - ${oneLine(ref.title)}\n")
                    writer.write(path)
                    writer.write("\n")
                    written++
                }
            }
            val bytes = copyVerified(app, temp, destination)
            Result(written, refs.size - written, bytes)
        } finally { temp.delete() }
    }

    // DATA is a read-only lookup of existing audio paths, not a request for broad
    // file access. Some MediaStore providers may withhold paths; omit those tracks.
    @Suppress("DEPRECATION")
    private fun readPaths(context: Context): Map<Long, String> {
        val paths = mutableMapOf<Long, String>()
        try {
            context.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.DATA),
                "${MediaStore.Audio.Media.IS_MUSIC} != 0", null, null
            )?.use { cursor ->
                val id = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val path = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATA)
                while (cursor.moveToNext()) {
                    val value = cursor.getString(path) ?: continue
                    // Each path must fit exactly one playlist line. Do not allow
                    // untrusted tags or unusual filenames to inject M3U directives.
                    if (value.startsWith('/') && value.none { it.isISOControl() }) {
                        paths[cursor.getLong(id)] = value
                    }
                }
            }
        } catch (_: SecurityException) { /* no readable path */ }
          catch (_: IllegalArgumentException) { /* provider does not expose DATA */ }
        return paths
    }

    private fun oneLine(value: String): String = value.map { if (it.isISOControl()) ' ' else it }.joinToString("")

    suspend fun exportHistory(context: Context, destination: Uri): Result = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        val events = PlayEventStore.snapshot(app) { it.playEvents().readAllForBackup() }
        val temp = File.createTempFile("rexy-history-", ".json", app.cacheDir)
        try {
            JsonWriter(temp.bufferedWriter(Charsets.UTF_8)).use { w ->
                w.setIndent("  ")
                w.beginObject()
                w.name("format").value("rexy-listening-history")
                w.name("version").value(2L)
                w.name("songKeyVersion").value(1L)
                w.name("exportedAtMs").value(System.currentTimeMillis())
                w.name("count").value(events.size.toLong())
                w.name("events").beginArray()
                for (event in events) {
                    coroutineContext.ensureActive()
                    w.beginObject()
                    w.name("songKey").value(event.songKey)
                    event.sessionId?.let { w.name("sessionId").value(it) }
                    w.name("title").value(event.title)
                    w.name("artist").value(event.artist)
                    w.name("album").value(event.album)
                    w.name("durationMs").value(event.durationMs)
                    w.name("startedAtMs").value(event.startedAtMs)
                    w.name("listenedMs").value(event.listenedMs)
                    w.name("completed").value(event.completed)
                    w.writeListeningBehavior(event.behavior)
                    w.endObject()
                }
                w.endArray()
                w.endObject()
            }
            Result(events.size, 0, copyVerified(app, temp, destination))
        } finally { temp.delete() }
    }

    private suspend fun copyVerified(context: Context, temp: File, destination: Uri): Long {
        val expected = temp.inputStream().use { digest(it) }
        val resolver = context.contentResolver
        val output = resolver.openOutputStream(destination, "w") ?: error("Could not open selected file.")
        output.use { stream ->
            temp.inputStream().use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    coroutineContext.ensureActive()
                    val n = input.read(buffer)
                    if (n < 0) break
                    stream.write(buffer, 0, n)
                }
                stream.flush()
            }
        }
        val actual = resolver.openInputStream(destination)?.use { digest(it) }
            ?: error("Could not read back exported file.")
        check(expected.contentEquals(actual)) { "Export verification failed." }
        return temp.length()
    }

    private suspend fun digest(input: InputStream): ByteArray {
        val hash = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        while (true) {
            coroutineContext.ensureActive()
            val n = input.read(buffer)
            if (n < 0) break
            hash.update(buffer, 0, n)
        }
        return hash.digest()
    }
}
