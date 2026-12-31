package com.rex.rexy.data.backup

import android.content.Context
import android.net.Uri
import android.util.JsonWriter
import com.rex.rexy.data.local.*
import com.rex.rexy.data.metadata.audioDigest
import com.rex.rexy.data.lyrics.LyricsRepository
import com.rex.rexy.data.lyrics.LYRIC_DRAFT_SOURCE
import com.rex.rexy.data.lyrics.LyricsTimingStore
import com.rex.rexy.data.settings.RecentSearches
import com.rex.rexy.data.settings.RexySettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.coroutineContext

/** Versioned interchange format, deliberately independent of Room's schema. */
object RexyBackupExporter {
    const val FORMAT = "rexy-backup"
    const val VERSION = 11

    data class Result(val bytes: Long, val warnings: List<String>)

    private data class Snapshot(
        val favorites: List<FavoriteEntry>,
        val playlists: List<PlaylistEntry>,
        val tracks: List<PlaylistTrack>,
        val lyrics: List<LyricsEntry>,
        val lyricsSourceChoices: List<LyricsSourceChoice>,
        val timing: List<LyricsTimingEntry>,
        val eventCount: Int,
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
        val library = try { LocalSongReader.read(app) } catch (_: SecurityException) { emptyList() }
        val pinnedKeys = library.filter { it.persistentKey != null }.mapTo(HashSet(), LocalSong::stableKey)
        val eventAliasKeys = HashSet<String>()
        val work = coroutineContext
        val eventFile = File.createTempFile("rexy-event-export-", ".json", app.cacheDir)
        try {
            val snapshot = PlayEventStore.snapshot(app) { db ->
                val count = JsonWriter(eventFile.bufferedWriter(Charsets.UTF_8)).use { writer ->
                    writer.beginArray()
                    val size = db.playEvents().forEachBackupEvent { event ->
                        work.ensureActive()
                        writer.writeListeningEvent(event)
                        if (event.songKey in pinnedKeys) eventAliasKeys.add(event.songKey)
                    }
                    writer.endArray()
                    size
                }
                Snapshot(
                    db.favorites().readAll(),
                    db.playlists().readAllForBackup(),
                    db.playlists().readAllTracksForBackup(),
                    db.lyrics().readAllForBackup(),
                    db.lyrics().sourceChoicesForBackup(),
                    db.lyricsTiming().readAll(),
                    count,
                    db.collections().readCollection("history"),
                    db.memories().readAll(),
                    db.musicMetadata().corrections(),
                    db.songFileIdentities().all(),
                    db.collections().importCount("lyrics-timing:stable-key-v1") > 0
                )
            }
            val warnings = mutableListOf<String>()
            val (drafts, savedLyrics) = snapshot.lyrics.partition { it.source == LYRIC_DRAFT_SOURCE }
            val exportableDrafts = drafts.filter { LyricsRepository.isValidDraftPayload(it.payload) }
            val exportableLyrics = savedLyrics.filter { LyricsRepository.isValidBackupPayload(it.payload, it.isSynced) }
            if (exportableLyrics.size != savedLyrics.size || exportableDrafts.size != drafts.size) {
                warnings += "Some older lyrics or drafts exceed this build’s backup limits or are malformed. Their local copies were kept."
            }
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
                snapshot.lyricsSourceChoices.forEach { add(it.songKey) }
                snapshot.timing.forEach { add(it.songKey) }
                addAll(eventAliasKeys)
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
            val recentSearches = RecentSearches.read(app).take(RecentSearches.MAX_ENTRIES)
            val temp = File.createTempFile("rexy-backup-", ".json", app.cacheDir)
            try {
                val counts = linkedMapOf(
                    "favorites" to snapshot.favorites.size,
                    "playlists" to snapshot.playlists.size,
                    "playlistTracks" to snapshot.tracks.size,
                    "lyrics" to exportableLyrics.size,
                    "lyricsDrafts" to exportableDrafts.size,
                    "lyricsSourceChoices" to snapshot.lyricsSourceChoices.size,
                    "lyricsTiming" to snapshot.timing.size,
                    "playEvents" to snapshot.eventCount,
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
                    w.array("lyrics", exportableLyrics) { entry ->
                        // Legacy URI is recovery metadata, not a portable identity.
                        song(entry.songKey, entry.title, entry.artist, entry.album, entry.durationMs)
                        name("source").value(entry.source)
                        name("payload").value(entry.payload)
                        name("isSynced").value(entry.isSynced)
                        name("legacyUri").value(entry.legacyUri)
                    }
                    w.array("lyricsDrafts", exportableDrafts) { entry ->
                        song(entry.songKey, entry.title, entry.artist, entry.album, entry.durationMs)
                        name("payload").value(entry.payload)
                    }
                    w.array("lyricsSourceChoices", snapshot.lyricsSourceChoices) { choice ->
                        name("songKey").value(choice.songKey)
                        name("source").value(choice.source)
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
                // Android's JsonWriter cannot append a pre-serialized value. Replace the final root brace.
                RandomAccessFile(temp, "rw").use { it.setLength(it.length() - 1) }
                java.io.FileOutputStream(temp, true).buffered().use { output ->
                    output.write(",\"playEvents\":".toByteArray(Charsets.UTF_8))
                    eventFile.inputStream().use { it.copyTo(output) }
                    output.write('}'.code)
                }
                // Do not overwrite a destination with a backup that this build cannot restore.
                RexyBackupRestorer.validateGenerated(temp)
                coroutineContext.ensureActive()
                val expectedHash = temp.inputStream().use { digest(it) }
                val resolver = app.contentResolver
                val output = resolver.openOutputStream(destination, "wt") ?: error("Could not open the selected file.")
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
        } finally {
            eventFile.delete()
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
