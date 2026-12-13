package com.rex.rexy.data.backup

import android.content.Context
import android.net.Uri
import android.util.JsonReader
import android.util.JsonWriter
import com.rex.rexy.data.local.*
import com.rex.rexy.data.metadata.audioDigest
import com.rex.rexy.data.lyrics.LyricsRepository
import com.rex.rexy.data.lyrics.LyricsTimingStore
import com.rex.rexy.data.settings.RexySettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Callable
import kotlin.coroutines.coroutineContext

/** Versioned interchange format, deliberately independent of Room's schema. */
object RexyBackupExporter {
    const val FORMAT = "rexy-backup"
    const val VERSION = 6

    data class Result(val bytes: Long, val warnings: List<String>)

    private data class Snapshot(
        val favorites: List<FavoriteEntry>,
        val playlists: List<PlaylistEntry>,
        val tracks: List<PlaylistTrack>,
        val lyrics: List<LyricsEntry>,
        val timing: List<LyricsTimingEntry>,
        val events: List<PlayEvent>,
        val recent: List<MusicCollectionEntry>,
        val memories: List<SongMemory>,
        val corrections: List<com.rex.rexy.data.metadata.MetadataCorrection>,
        val identities: List<SongFileIdentity>,
        val timingMigrationComplete: Boolean
    )

    fun suggestedName(): String = "Rexy-${SimpleDateFormat("yyyy-MM-dd_HHmmss", Locale.ROOT).format(Date())}.rexybackup"

    suspend fun export(context: Context, destination: Uri): Result = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        MusicCollections.prepareForBackup(app)
        LyricsRepository.prepareForBackup(app)
        LyricsTimingStore.prepare(app)
        val db = RexyDatabase.create(app)
        // One transaction captures a consistent snapshot of all database tables.
        val snapshot = db.runInTransaction(Callable {
            Snapshot(
                db.favorites().readAll(),
                db.playlists().readAllForBackup(),
                db.playlists().readAllTracksForBackup(),
                db.lyrics().readAllForBackup(),
                db.lyricsTiming().readAll(),
                db.playEvents().readAllForBackup(),
                db.collections().readCollection("history"),
                db.memories().readAll(),
                db.musicMetadata().corrections(),
                db.songFileIdentities().all(),
                db.collections().importCount("lyrics-timing:stable-key-v1") > 0
            )
        })
        val warnings = mutableListOf<String>()
        val library = try { LocalSongReader.read(app) } catch (_: SecurityException) { emptyList() }
        val byKey = library.groupBy { it.stableKey }
        val byUri = library.associateBy { it.uri.toString() }
        val recent = snapshot.recent.map { entry ->
            val song = byUri[entry.uri]?.takeIf {
                SongKey.normalize(it.title) == SongKey.normalize(entry.title) &&
                    SongKey.normalize(it.artist) == SongKey.normalize(entry.artist) &&
                    (entry.durationMs <= 0L || kotlin.math.abs(it.durationMs - entry.durationMs) <= 1000L)
            }
            song ?: byKey[entry.toLocalSong().stableKey]?.singleOrNull() ?: entry.toLocalSong()
        }.distinctBy { it.stableKey }
        val keysWithData = buildSet {
            snapshot.favorites.forEach { add(it.songKey) }
            snapshot.tracks.forEach { add(it.songKey) }
            snapshot.lyrics.forEach { add(it.songKey) }
            snapshot.timing.forEach { add(it.songKey) }
            snapshot.events.forEach { add(it.songKey) }
            snapshot.memories.forEach { add(it.songKey) }
            recent.forEach { add(it.stableKey) }
        }
        val mappedKeys = snapshot.identities.mapTo(HashSet()) { it.songKey }
        val collisionAliases = library.filter {
            it.persistentKey != null && it.stableKey in keysWithData && it.stableKey !in mappedKeys
        }.mapNotNull { song ->
            coroutineContext.ensureActive()
            val digest = runCatching { audioDigest(app, song.uri) }.getOrNull()
            digest?.let { SongFileIdentity(song.stableKey, "", song.tagKey, it) }
        }
        val identities = snapshot.identities.map { identity ->
            byKey[identity.songKey]?.singleOrNull()?.let { identity.copy(tagKey = it.tagKey) } ?: identity
        } + collisionAliases
        if (!snapshot.timingMigrationComplete) {
            warnings += "Some legacy timing offsets could not be migrated. Their original preferences remain on this device."
        }
        if (snapshot.lyrics.any { it.legacyUri != null }) {
            warnings += "Unmatched legacy lyrics are included as recovery records. They require matching before use on another device."
        }
        if (snapshot.favorites.any { it.legacy }) {
            warnings += "Some legacy favorites still require library matching."
        }
        // Previously migrated URI-only offsets may still be unmatched. Do not
        // re-apply those old values or pretend they have portable identities.
        val oldTiming = app.getSharedPreferences("rexy_lyrics_timing", Context.MODE_PRIVATE).all
        if (snapshot.timingMigrationComplete && oldTiming.any { (key, value) -> value is Int && key !in byUri }) {
            warnings += "Some old URI-only timing records cannot be exported as portable offsets."
        }
        val autoFetch = RexySettings.autoFetchLyrics(app)
        val keepAwake = RexySettings.keepLyricsScreenAwake(app)
        val recentSearches = app.getSharedPreferences("rexy_search", Context.MODE_PRIVATE)
            .getString("recent", "").orEmpty().split('\n').filter { it.isNotBlank() }.take(8)
        val temp = File.createTempFile("rexy-backup-", ".json", app.cacheDir)
        try {
            val counts = linkedMapOf(
                "favorites" to snapshot.favorites.size,
                "playlists" to snapshot.playlists.size,
                "playlistTracks" to snapshot.tracks.size,
                "lyrics" to snapshot.lyrics.size,
                "lyricsTiming" to snapshot.timing.size,
                "playEvents" to snapshot.events.size,
                "recentSongs" to recent.size,
                "metadataCorrections" to snapshot.corrections.size,
                "songFileIdentities" to identities.size,
                "songMemories" to snapshot.memories.size
            )
            JsonWriter(temp.outputStream().bufferedWriter(Charsets.UTF_8)).use { w ->
                w.setIndent("  ")
                w.beginObject()
                w.name("format").value(FORMAT)
                w.name("version").value(VERSION.toLong())
                w.name("createdAtMs").value(System.currentTimeMillis())
                w.name("songKeyVersion").value(1L)
                w.name("counts").beginObject()
                counts.forEach { (name, count) -> w.name(name).value(count.toLong()) }
                w.endObject()
                w.array("favorites", snapshot.favorites) { entry ->
                    song(entry.songKey, entry.title, entry.artist, entry.album, entry.durationMs)
                    name("sortOrder").value(entry.sortOrder)
                    name("legacy").value(entry.legacy)
                }
                w.array("playlists", snapshot.playlists) { entry ->
                    name("id").value(entry.id)
                    name("name").value(entry.name)
                    name("createdAtMs").value(entry.createdAtMs)
                }
                w.array("playlistTracks", snapshot.tracks) { entry ->
                    name("playlistId").value(entry.playlistId)
                    song(entry.songKey, entry.title, entry.artist, entry.album, entry.durationMs)
                    name("position").value(entry.position)
                }
                w.array("lyrics", snapshot.lyrics) { entry ->
                    // Legacy URI is recovery metadata, not a portable identity.
                    song(entry.songKey, entry.title, entry.artist, entry.album, entry.durationMs)
                    name("source").value(entry.source)
                    name("payload").value(entry.payload)
                    name("isSynced").value(entry.isSynced)
                    name("legacyUri").value(entry.legacyUri)
                }
                w.array("metadataCorrections", snapshot.corrections) { correction ->
                    name("songKey").value(correction.originalKey)
                    name("title").value(correction.correctedTitle)
                    name("artist").value(correction.correctedArtist)
                    name("album").value(correction.correctedAlbum)
                    name("recording").value(correction.selectedRecording)
                    name("artists").value(correction.selectedArtists)
                }
                w.array("songFileIdentities", identities) { identity ->
                    name("songKey").value(identity.songKey)
                    name("tagKey").value(identity.tagKey)
                    name("audioDigest").value(identity.audioDigest)
                }
                w.array("lyricsTiming", snapshot.timing) { entry ->
                    name("songKey").value(entry.songKey)
                    name("offsetMs").value(entry.offsetMs.toLong())
                    entry.calibration?.let { marks ->
                        name("calibration").beginObject()
                        name("fingerprint").value(marks.fingerprint)
                        name("firstLineMs").value(marks.firstLineMs)
                        name("firstVoiceMs").value(marks.firstVoiceMs)
                        name("lastLineMs").value(marks.lastLineMs)
                        name("lastVoiceMs").value(marks.lastVoiceMs)
                        name("offsetAtMarkMs").value(marks.offsetAtMarkMs.toLong())
                        endObject()
                    }
                }
                w.array("playEvents", snapshot.events) { entry ->
                    // Local auto-increment IDs are not portable identities.
                    song(entry.songKey, entry.title, entry.artist, entry.album, entry.durationMs)
                    name("startedAtMs").value(entry.startedAtMs)
                    name("listenedMs").value(entry.listenedMs)
                    name("completed").value(entry.completed)
                }
                w.array("recentSongs", recent) { entry ->
                    song(entry.stableKey, entry.title, entry.artist, entry.album, entry.durationMs)
                }
                w.array("songMemories", snapshot.memories) { entry ->
                    song(entry.songKey, entry.title, entry.artist, entry.album, entry.durationMs)
                    name("id").value(entry.id)
                    name("text").value(entry.text)
                    name("createdAtMs").value(entry.createdAtMs)
                    name("updatedAtMs").value(entry.updatedAtMs)
                    entry.playbackPositionMs?.let { name("playbackPositionMs").value(it) }
                    entry.lyricText?.let { name("lyricText").value(it) }
                }
                w.name("settings").beginObject()
                w.name("autoFetchLyrics").value(autoFetch)
                w.name("keepLyricsScreenAwake").value(keepAwake)
                w.name("recentSearches").beginArray()
                recentSearches.forEach { w.value(it) }
                w.endArray()
                w.endObject()
                w.name("warnings").beginArray()
                warnings.forEach { w.value(it) }
                w.endArray()
                w.endObject()
            }
            verifyGenerated(temp, counts)
            val expectedHash = temp.inputStream().use { digest(it) }
            val resolver = app.contentResolver
            val output = resolver.openOutputStream(destination, "w") ?: error("Could not open the selected file.")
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
            val actualHash = resolver.openInputStream(destination)?.use { digest(it) }
                ?: error("Backup was written, but could not be read back for verification.")
            check(expectedHash.contentEquals(actualHash)) { "Backup verification failed. Do not rely on this file." }
            Result(temp.length(), warnings.toList())
        } finally {
            temp.delete()
        }
    }

    private fun JsonWriter.song(key: String, title: String, artist: String, album: String, durationMs: Long) {
        name("songKey").value(key)
        name("title").value(title)
        name("artist").value(artist)
        name("album").value(album)
        name("durationMs").value(durationMs)
    }

    private inline fun <T> JsonWriter.array(label: String, values: List<T>, block: JsonWriter.(T) -> Unit) {
        name(label).beginArray()
        values.forEach { value ->
            beginObject()
            block(value)
            endObject()
        }
        endArray()
    }

    // This checks the file we just wrote, not untrusted restore input.
    private fun verifyGenerated(file: File, expected: Map<String, Int>) {
        JsonReader(file.bufferedReader(Charsets.UTF_8)).use { reader ->
            var format: String? = null
            var version = -1
            val actual = mutableMapOf<String, Int>()
            reader.beginObject()
            while (reader.hasNext()) {
                when (val field = reader.nextName()) {
                    "format" -> format = reader.nextString()
                    "version" -> version = reader.nextInt()
                    in expected.keys -> {
                        reader.beginArray()
                        var count = 0
                        while (reader.hasNext()) { reader.skipValue(); count++ }
                        reader.endArray()
                        actual[field] = count
                    }
                    else -> reader.skipValue()
                }
            }
            reader.endObject()
            check(reader.peek() == android.util.JsonToken.END_DOCUMENT)
            check(format == FORMAT && version == VERSION && actual == expected) { "Invalid generated backup." }
        }
    }

    private fun digest(input: InputStream): ByteArray {
        val hash = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            hash.update(buffer, 0, n)
        }
        return hash.digest()
    }
}
