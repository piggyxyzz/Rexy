package com.rex.rexy.data.backup

import android.content.Context
import android.net.Uri
import android.util.JsonReader
import android.util.JsonToken
import com.rex.rexy.data.local.*
import com.rex.rexy.data.metadata.MetadataCorrection
import com.rex.rexy.data.lyrics.LyricsRepository
import com.rex.rexy.data.lyrics.LyricsCalibration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FilterInputStream
import java.io.InputStream
import java.nio.charset.CodingErrorAction
import java.util.Locale
import java.util.concurrent.Callable
import java.util.UUID
import kotlin.coroutines.coroutineContext

/** Reads current and legacy interchange formats. No database writes are made during inspection. */
object RexyBackupRestorer {
    private const val MAX_BYTES = 16L * 1024 * 1024
    private const val MAX_ROWS = 100_000
    private const val MAX_NUMBER = 1_000_000_000_000L
    private const val MAX_TIME = 253_402_300_799_999L
    private val keyPattern = Regex("[0-9a-f]{24}")
    private val restoreLock = Mutex()

    internal data class SongRef(val key: String, val title: String, val artist: String,
        val album: String, val durationMs: Long)
    internal data class Data(
        val favorites: List<FavoriteEntry>, val playlists: List<PlaylistEntry>,
        val tracks: List<PlaylistTrack>, val lyrics: List<LyricsEntry>,
        val timing: List<LyricsTimingEntry>, val events: List<PlayEvent>,
        val recent: List<SongRef>, val autoFetch: Boolean, val keepAwake: Boolean,
        val searches: List<String>, val memories: List<SongMemory>,
        val corrections: List<MetadataCorrection>,
        val identities: List<SongFileIdentity>
    )
    class Preview internal constructor(
        internal val data: Data,
        val counts: Map<String, Int>, val matchedSongs: Int, val missingSongs: Int,
        val warnings: List<String>
    )
    data class Result(val added: Int, val existing: Int, val warnings: List<String>)

    // Limit input even when a document provider cannot report file length.
    private class BoundedInput(input: InputStream) : FilterInputStream(input) {
        private var total = 0L
        private fun count(n: Int) {
            if (n > 0) total += n
            require(total <= MAX_BYTES) { "Backup exceeds this build's 16 MiB restore limit." }
        }
        override fun read(): Int = super.read().also { if (it >= 0) count(1) }
        override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also { count(it) }
    }

    private class Parser(private val reader: JsonReader) {
        private var nodes = 0
        fun value(depth: Int = 0): Any? {
            require(depth <= 12 && ++nodes <= 1_500_000) { "Backup structure is too large." }
            return when (reader.peek()) {
                JsonToken.BEGIN_OBJECT -> {
                    val fields = linkedMapOf<String, Any?>()
                    reader.beginObject()
                    while (reader.hasNext()) {
                        val name = reader.nextName()
                        require(name.length <= 128 && !fields.containsKey(name) && fields.size < 100) { "Invalid or duplicate JSON field." }
                        fields[name] = value(depth + 1)
                    }
                    reader.endObject(); fields
                }
                JsonToken.BEGIN_ARRAY -> {
                    val items = ArrayList<Any?>()
                    reader.beginArray()
                    while (reader.hasNext()) {
                        require(items.size < MAX_ROWS) { "Too many records in this backup." }
                        items.add(value(depth + 1))
                    }
                    reader.endArray(); items
                }
                JsonToken.STRING -> reader.nextString().also { require(it.length <= 512_000) { "Backup text field is too large." } }
                JsonToken.NUMBER -> reader.nextString().toLongOrNull() ?: error("Invalid integer in backup.")
                JsonToken.BOOLEAN -> reader.nextBoolean()
                JsonToken.NULL -> { reader.nextNull(); null }
                else -> error("Invalid JSON backup.")
            }
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun obj(value: Any?): Map<String, Any?> = value as? Map<String, Any?> ?: error("Expected a JSON object.")
    private fun Map<String, Any?>.str(name: String, max: Int = 4096, blank: Boolean = true): String =
        (get(name) as? String ?: error("Missing or invalid $name.")).also {
            require(it.length <= max && (blank || it.isNotBlank())) { "Invalid $name." }
        }
    private fun Map<String, Any?>.num(name: String, min: Long = 0, max: Long = MAX_NUMBER): Long =
        (get(name) as? Long ?: error("Missing or invalid $name.")).also { require(it in min..max) { "Invalid $name." } }
    private fun Map<String, Any?>.bool(name: String): Boolean = get(name) as? Boolean ?: error("Missing or invalid $name.")
    private inline fun <reified T : Enum<T>> Map<String, Any?>.enum(name: String): T? {
        if (name !in this) return null
        val value = str(name, 40, false)
        return enumValues<T>().firstOrNull { it.name == value } ?: error("Invalid $name.")
    }
    private fun Map<String, Any?>.array(name: String): List<*> = get(name) as? List<*> ?: error("Missing or invalid $name.")
    private fun Map<String, Any?>.song(
        editedKeys: Set<String>, legacy: Boolean = false, historicalSession: Boolean = false
    ): SongRef {
        val k = str("songKey", 16_384, false)
        val t = str("title"); val a = str("artist"); val b = str("album"); val d = num("durationMs")
        val tagKey = SongKey.of(t, a, b, d)
        require(if (legacy) k.startsWith("legacy:") && k.length > 7
            else keyPattern.matches(k) && (historicalSession || k == tagKey || k in editedKeys || tagKey in editedKeys)) {
            "Invalid song identity."
        }
        return SongRef(k, t, a, b, d)
    }
    private fun <T, K> List<T>.unique(label: String, key: (T) -> K): List<T> {
        require(map(key).toSet().size == size) { "Duplicate $label records in backup." }
        return this
    }

    suspend fun inspect(context: Context, uri: Uri): Preview = withContext(Dispatchers.IO) {
        val root = context.contentResolver.openInputStream(uri)?.use { input ->
            val decoder = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
            JsonReader(java.io.InputStreamReader(BoundedInput(input), decoder)).use { reader ->
                reader.isLenient = false
                val value = obj(Parser(reader).value())
                require(reader.peek() == JsonToken.END_DOCUMENT) { "Unexpected content after backup." }
                value
            }
        } ?: error("Could not read selected file.")
        require(root.str("format") == RexyBackupExporter.FORMAT) { "This is not a Rexy backup." }
        val version = root.num("version")
        require(version in 1L..RexyBackupExporter.VERSION.toLong()) { "Unsupported backup version." }
        require(root.num("songKeyVersion") == 1L) { "Unsupported song identity version." }
        root.num("createdAtMs", max = MAX_TIME)
        val labels = linkedMapOf("favorites" to "Favorites", "playlists" to "Playlists",
            "playlistTracks" to "Playlist tracks", "lyrics" to "Saved lyrics",
            "lyricsTiming" to "Timing adjustments", "playEvents" to "Listening events", "recentSongs" to "Recent songs")
        if (version >= 2L) labels["songMemories"] = "Song memories"
        if (version >= 5) labels["metadataCorrections"] = "Song information edits"
        if (version >= 6) labels["songFileIdentities"] = "Edited audio file identities"
        val manifest = obj(root["counts"])
        val counts = labels.map { (field, label) ->
            val size = root.array(field).size
            require(manifest.num(field) == size.toLong()) { "Record count mismatch for $label." }
            label to size
        }.toMap()
        require(counts.values.sum() <= MAX_ROWS) { "Too many records in this backup." }
        val identities = if (version >= 6) root.array("songFileIdentities").map { raw ->
            val row = obj(raw)
            val key = row.str("songKey", 24, false)
            val tags = row.str("tagKey", 24, false)
            val digest = row.str("audioDigest", 64, false)
            require(keyPattern.matches(key) && keyPattern.matches(tags) && digest.matches(Regex("[0-9a-f]{64}"))) {
                "Invalid edited audio file identity."
            }
            SongFileIdentity(key, "", tags, digest)
        }.unique("edited audio file identities") { it.songKey } else emptyList()
        val editedKeys = identities.mapTo(HashSet()) { it.songKey }
        val favorites = root.array("favorites").map { raw ->
            val row = obj(raw); val s = row.song(editedKeys)
            FavoriteEntry(s.key, s.title, s.artist, s.album, s.durationMs,
                row.num("sortOrder", -MAX_NUMBER), row.bool("legacy"))
        }.unique("favorite") { it.songKey }
        val playlists = root.array("playlists").map { raw ->
            val row = obj(raw)
            val id = row.str("id", 128, false)
            val name = row.str("name", 80, false)
            PlaylistEntry(id, name, row.num("createdAtMs", max = MAX_TIME))
        }.unique("playlist") { it.id }
        val playlistIds = playlists.map { it.id }.toSet()
        val tracks = root.array("playlistTracks").map { raw ->
            val row = obj(raw); val s = row.song(editedKeys); val id = row.str("playlistId", 128, false)
            require(id in playlistIds) { "Playlist track has no parent playlist." }
            PlaylistTrack(id, s.key, s.title, s.artist, s.album, s.durationMs, row.num("position"))
        }.unique("playlist track") { it.playlistId to it.songKey }
        val lyrics = root.array("lyrics").map { raw ->
            val row = obj(raw)
            val source = row.str("source", 32, false)
            require(source in setOf("fetched", "embedded", "user")) { "Unknown lyrics source." }
            val legacy = row["legacyUri"] != null
            if (legacy) {
                row.str("legacyUri", 16_384)
                require(source == "fetched") { "Invalid legacy lyrics source." }
            }
            val s = row.song(editedKeys, legacy)
            val payload = row.str("payload", 512_000, false)
            val synced = row.bool("isSynced")
            require(LyricsRepository.isValidBackupPayload(payload, synced)) { "Invalid saved lyrics payload." }
            // A foreign MediaStore URI is never evidence of a local match. The
            // non-null empty flag keeps this recoverable via metadata matching.
            LyricsEntry(s.key, source, s.title, s.artist, s.album, s.durationMs, payload, synced,
                if (legacy) "" else null)
        }.unique("lyrics") { it.songKey to it.source }
        val corrections = if (version >= 5) root.array("metadataCorrections").map { raw ->
            val row = obj(raw)
            MetadataCorrection(row.str("songKey", 24, false), row.str("title", 200, false),
                row.str("artist", 200, false), row["album"]?.let { row.str("album", 200, false) },
                row["recording"]?.let { row.str("recording", 36, false) },
                row["artists"]?.let { row.str("artists", 4096, false) })
        }.unique("song information") { it.originalKey } else emptyList()
        val timing = root.array("lyricsTiming").map { raw ->
            val row = obj(raw); val k = row.str("songKey", 24, false)
            require(keyPattern.matches(k)) { "Invalid timing song identity." }
            val calibration = if (version >= 4 && "calibration" in row) {
                val marks = obj(row["calibration"])
                LyricsCalibration(
                    marks.str("fingerprint", 64, false),
                    marks.num("firstLineMs"), marks.num("firstVoiceMs"),
                    marks.num("lastLineMs"), marks.num("lastVoiceMs"),
                    marks.num("offsetAtMarkMs", -5000, 5000).toInt()
                )
            } else null
            LyricsTimingEntry(k, row.num("offsetMs", -5000, 5000).toInt(), calibration)
        }.unique("timing") { it.songKey }
        val events = root.array("playEvents").map { raw ->
            val row = obj(raw)
            val sessionId = if (version >= 7 && "sessionId" in row) row.str("sessionId", 36, false).also {
                require(UUID.fromString(it).toString() == it) { "Invalid listening session identity." }
            } else null
            // The captured identity can outlive the file and its current tags.
            val s = row.song(editedKeys, historicalSession = sessionId != null)
            val started = row.num("startedAtMs", max = MAX_TIME)
            val listened = row.num("listenedMs")
            val behavior = if (version >= 8 && "behavior" in row) {
                require(sessionId != null) { "Listening behavior requires a session identity." }
                val signals = obj(row["behavior"])
                val depth = signals.enum<ListeningDepth>("depth")
                require((depth == ListeningDepth.SAMPLE) == (listened < ListeningRules.SAMPLE_LIMIT_MS)) {
                    "Invalid listening depth."
                }
                ListeningBehavior(
                    depth = depth,
                    uniqueHeardMs = signals["uniqueHeardMs"]?.let { signals.num("uniqueHeardMs") },
                    lastPositionMs = signals["lastPositionMs"]?.let { signals.num("lastPositionMs") },
                    startReason = signals.enum<ListeningStart>("startReason"),
                    endReason = signals.enum<ListeningEnd>("endReason"),
                    interruptionCount = signals["interruptionCount"]?.let {
                        signals.num("interruptionCount", max = Int.MAX_VALUE.toLong()).toInt()
                    },
                    lastMeaningfulAtMs = signals["lastMeaningfulAtMs"]?.let {
                        signals.num("lastMeaningfulAtMs", min = started, max = MAX_TIME)
                    }
                )
            } else null
            PlayEvent(songKey = s.key, title = s.title, artist = s.artist, album = s.album,
                durationMs = s.durationMs, startedAtMs = started, listenedMs = listened,
                completed = row.bool("completed"), sessionId = sessionId, behavior = behavior)
        }
        events.mapNotNull(PlayEvent::sessionId).unique("listening session") { it }
        val recent = root.array("recentSongs").map { obj(it).song(editedKeys) }.unique("recent song") { it.key }
        require(recent.size <= 20) { "Too many recent songs." }
        val memories = if (version >= 2L) root.array("songMemories").map { raw ->
            val row = obj(raw); val s = row.song(editedKeys)
            val id = row.str("id", 128, false)
            val created = row.num("createdAtMs", max = MAX_TIME)
            val updated = row.num("updatedAtMs", min = created, max = MAX_TIME)
            val position = if (version >= 3L && row["playbackPositionMs"] != null) {
                row.num("playbackPositionMs")
            } else null
            val lyric = if (version >= 3L && row["lyricText"] != null) {
                require(position != null) { "A lyric association requires a playback position." }
                row.str("lyricText", SongMemoryStore.MAX_LYRIC, false)
            } else null
            SongMemory(id, s.key, s.title, s.artist, s.album, s.durationMs,
                row.str("text", SongMemoryStore.MAX_TEXT, blank = position != null),
                created, updated, position, lyric)
        }.unique("song memory") { it.id } else emptyList()
        val settings = obj(root["settings"])
        val searches = settings.array("recentSearches").map {
            (it as? String ?: error("Invalid search history.")).also { text ->
                require(text.length <= 4096 && text.isNotBlank() && '\n' !in text) { "Invalid search history." }
            }
        }
        require(searches.size <= 8) { "Too many recent searches." }
        val warnings = root.array("warnings").map {
            (it as? String ?: error("Invalid backup warning.")).also { text -> require(text.length <= 4096) }
        }
        require(warnings.size <= 20) { "Too many backup warnings." }
        val library = readLibrary(context, identities).songs
        val keys = buildSet {
            favorites.forEach { add(it.songKey) }; tracks.forEach { add(it.songKey) }
            lyrics.forEach { add(it.songKey) }; timing.forEach { add(it.songKey) }
            events.forEach { add(it.songKey) }; recent.forEach { add(it.key) }
            memories.forEach { add(it.songKey) }
            corrections.forEach { add(it.originalKey) }
        }
        val matched = keys.count { it in library }
        Preview(Data(favorites, playlists, tracks, lyrics, timing, events, recent,
            settings.bool("autoFetchLyrics"), settings.bool("keepLyricsScreenAwake"), searches, memories, corrections, identities),
            counts, matched, keys.size - matched, warnings)
    }

    private data class RestoreLibrary(val songs: Map<String, LocalSong>, val conflicts: Set<String>)

    private fun readLibrary(context: Context, incoming: List<SongFileIdentity>): RestoreLibrary {
        val current = RexyDatabase.create(context).songFileIdentities().all()
        val known = current.associateBy { it.songKey }
        val raw = try { LocalSongReader.readRaw(context) } catch (_: SecurityException) { emptyList() }
        val naturalKeys = raw.mapTo(HashSet()) { it.tagKey }
        val pending = incoming.filter { it.songKey !in known }
        val matched = SongFileIdentities.portableMatches(context, raw, pending, current)
            .mapTo(HashSet()) { it.songKey }
        val conflicts = incoming.filter { identity ->
            val local = known[identity.songKey]
            if (local != null) local.audioDigest != identity.audioDigest
            else identity.songKey in naturalKeys && identity.songKey !in matched
        }.mapTo(HashSet()) { it.songKey }
        val rows = current + pending.filter { it.songKey !in conflicts }
        val songs = SongFileIdentities.resolve(context, raw, rows)
            .filter { it.stableKey !in conflicts }.groupBy { it.stableKey }.mapNotNull { (key, entries) ->
                entries.singleOrNull()?.let { key to it }
            }.toMap()
        return RestoreLibrary(songs, conflicts)
    }

    suspend fun restore(context: Context, preview: Preview): Result = withContext(Dispatchers.IO) {
        restoreLock.withLock {
            val app = context.applicationContext
            val data = preview.data
            // The preview is the validated in-memory snapshot, not a second read
            // from a document that could have changed since the user confirmed.
            val dir = File(app.filesDir, "restore-safety")
            check(dir.isDirectory || dir.mkdirs()) { "Could not create safety backup folder." }
            val safety = File.createTempFile("before-restore-", ".rexybackup", dir)
            try {
                val backup = RexyBackupExporter.export(app, Uri.fromFile(safety))
                require(backup.bytes <= MAX_BYTES) { "Safety backup exceeds the restore limit; no data merged." }
                // Also validate the safety file with the same importer before use.
                inspect(app, Uri.fromFile(safety))
            } catch (e: Exception) {
                safety.delete(); throw e
            }
            coroutineContext.ensureActive()
            val library = readLibrary(app, data.identities)
            val db = RexyDatabase.create(app)
            val warnings = mutableListOf<String>()
            // The DB merge is atomic. Complete post-commit preference/publish work
            // even if the Settings screen leaves composition during the transaction.
            withContext(NonCancellable + Dispatchers.IO) {
                val result = db.runInTransaction(Callable { merge(db, data, library) })
                warnings += result.warnings
                if (data.identities.isNotEmpty()) SongFileIdentities.notifyRestored()
                try { mergePreferences(app, data, warnings) }
                catch (e: Exception) { warnings += "Data merged, but some preferences could not be saved. Retry restore if needed." }
                try { MusicCollections.refreshAfterRestore(app) }
                catch (e: Exception) { warnings += "Data saved. Restart Rexy to refresh favorites and recent songs." }
                // Keep the most recent verified pre-restore snapshot only.
                dir.listFiles()?.filter { it != safety && it.name.startsWith("before-restore-") && it.extension == "rexybackup" }
                    ?.forEach { it.delete() }
                Result(result.added, result.existing, warnings.toList())
            }
        }
    }

    private fun merge(db: RexyDatabase, data: Data, resolved: RestoreLibrary): Result {
        val library = resolved.songs
        val conflicts = resolved.conflicts
        var added = 0; var existing = 0
        val warnings = mutableListOf<String>()
        val identityDao = db.songFileIdentities()
        val knownIdentities = identityDao.all().associateBy { it.songKey }
        if (conflicts.isNotEmpty()) warnings +=
            "Records for ${conflicts.size} edited song identities conflict with local files and remain available in the backup."
        data.identities.filter { it.songKey !in conflicts }.forEach { identity ->
            val local = knownIdentities[identity.songKey]
            if (local == null) {
                val song = library[identity.songKey]
                identityDao.put(if (song?.mediaPath == null) identity else identity.copy(path = song.mediaPath, tagKey = song.tagKey))
                added++
            } else if (local.audioDigest != identity.audioDigest) {
                warnings += "An edited file identity conflicts with a local file. The local identity was kept."
            } else existing++
        }
        val favoriteDao = db.favorites()
        var favoriteOrder = minOf(0L, favoriteDao.readAll().minOfOrNull { it.sortOrder } ?: 0L)
        // Existing favorite order stays intact; imported favorites go below it.
        data.favorites.filter { it.songKey !in conflicts }.sortedByDescending { it.sortOrder }.forEach { entry ->
            if (favoriteDao.insert(entry.copy(sortOrder = --favoriteOrder)) != -1L) added++ else existing++
        }
        val playlistDao = db.playlists()
        data.playlists.forEach { entry ->
            if (playlistDao.find(entry.id) == null) { playlistDao.insertPlaylist(entry); added++ }
            else existing++
        }
        val existingTracks = playlistDao.readAllTracksForBackup().map { it.playlistId to it.songKey }.toHashSet()
        data.tracks.filter { it.songKey !in conflicts }.groupBy { it.playlistId }.forEach { (id, tracks) ->
            var position = playlistDao.highestPosition(id) + 1L
            val inserts = tracks.sortedBy { it.position }.mapNotNull { track ->
                if (existingTracks.add(id to track.songKey)) { added++; track.copy(position = position++) }
                else { existing++; null }
            }
            if (inserts.isNotEmpty()) playlistDao.insertTracks(inserts)
        }
        data.lyrics.filter { it.songKey !in conflicts }.forEach { if (db.lyrics().insert(it) != -1L) added++ else existing++ }
        val metadata = db.musicMetadata()
        data.corrections.filter { it.originalKey !in conflicts }.forEach {
            if (metadata.correction(it.originalKey) == null) {
                metadata.putCorrection(it)
                added++
            } else existing++
        }
        data.timing.filter { it.songKey !in conflicts }.forEach { if (db.lyricsTiming().insert(it) != -1L) added++ else existing++ }
        data.memories.filter { it.songKey !in conflicts }.forEach { if (db.memories().insert(it) != -1L) added++ else existing++ }
        val (eventsAdded, eventsExisting) = mergeListeningEvents(db.playEvents(),
            data.events.filter { it.songKey !in conflicts })
        added += eventsAdded
        existing += eventsExisting
        val collections = db.collections()
        val current = collections.readCollection("history")
        val byUri = library.values.associateBy { it.uri.toString() }
        val known = current.map { entry ->
            val song = byUri[entry.uri]?.takeIf {
                SongKey.normalize(it.title) == SongKey.normalize(entry.title) &&
                    SongKey.normalize(it.artist) == SongKey.normalize(entry.artist) &&
                    (entry.durationMs <= 0L || kotlin.math.abs(it.durationMs - entry.durationMs) <= 1000L)
            }
            song?.stableKey ?: entry.toLocalSong().stableKey
        }.toHashSet()
        var recentOrder = minOf(0L, current.minOfOrNull { it.sortOrder } ?: 0L)
        var slots = (20 - current.size).coerceAtLeast(0)
        var skipped = 0
        data.recent.filter { it.key !in conflicts }.forEach { s ->
            if (!known.add(s.key)) existing++
            else if (slots == 0) { skipped++ }
            else {
                // Use a stable non-playable reference even if the song is present.
                // The presentation layer resolves it against the live library.
                collections.put(MusicCollectionEntry("history", "rexy://song/${s.key}", 0L,
                    s.title, s.artist, s.durationMs, s.album, 0L, --recentOrder))
                slots--; added++
            }
        }
        if (skipped > 0) warnings += "$skipped recent-song shortcuts did not fit the 20-item list. Listening events were retained separately."
        return Result(added, existing, warnings)
    }

    private fun mergePreferences(context: Context, data: Data, warnings: MutableList<String>) {
        val prefs = context.getSharedPreferences("rexy_settings", Context.MODE_PRIVATE)
        val edit = prefs.edit()
        if (!prefs.contains("auto_fetch_lyrics")) edit.putBoolean("auto_fetch_lyrics", data.autoFetch)
        if (!prefs.contains("keep_lyrics_screen_awake")) edit.putBoolean("keep_lyrics_screen_awake", data.keepAwake)
        if (!edit.commit()) warnings += "Could not save restored lyrics preferences."
        val search = context.getSharedPreferences("rexy_search", Context.MODE_PRIVATE)
        val current = search.getString("recent", "").orEmpty().split('\n').filter { it.isNotBlank() }
        val merged = (current + data.searches).distinctBy { it.lowercase(Locale.ROOT) }.take(8)
        if (!search.edit().putString("recent", merged.joinToString("\n")).commit()) warnings += "Could not save recent searches."
    }
}
