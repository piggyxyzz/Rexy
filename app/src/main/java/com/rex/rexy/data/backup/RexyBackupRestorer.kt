package com.rex.rexy.data.backup

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.util.JsonReader
import android.util.JsonToken
import com.rex.rexy.data.local.*
import com.rex.rexy.data.metadata.MetadataCorrection
import com.rex.rexy.data.lyrics.LyricsRepository
import com.rex.rexy.data.lyrics.LYRIC_DRAFT_SOURCE
import com.rex.rexy.data.lyrics.IMPORTED_LYRIC_SOURCE
import com.rex.rexy.data.lyrics.EDITED_LYRIC_SOURCE
import com.rex.rexy.data.lyrics.MAX_LYRICS_PAYLOAD_CHARS
import com.rex.rexy.data.lyrics.LyricsCalibration
import com.rex.rexy.data.settings.RecentSearches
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
import kotlin.coroutines.coroutineContext

/** Reads current and legacy interchange formats. Inspection only writes disposable staging files. */
object RexyBackupRestorer {
    private const val MAX_BYTES = 1024L * 1024 * 1024
    private const val MAX_EVENTS = 2_000_000
    private const val MAX_ROWS = 100_000
    private const val MAX_NUMBER = 1_000_000_000_000L
    private const val MAX_TIME = 253_402_300_799_999L
    private val keyPattern = Regex("[0-9a-f]{24}")
    private val restoreLock = Mutex()
    private var cleanedPreviews = false

    internal data class SongRef(val key: String, val title: String, val artist: String,
        val album: String, val durationMs: Long)
    internal data class Data(
        val favorites: List<FavoriteEntry>, val playlists: List<PlaylistEntry>,
        val tracks: List<PlaylistTrack>, val lyrics: List<LyricsEntry>,
        val lyricsSourceChoices: List<LyricsSourceChoice>,
        val timing: List<LyricsTimingEntry>,
        val recent: List<SongRef>, val autoFetch: Boolean, val keepAwake: Boolean,
        val searches: List<String>, val memories: List<SongMemory>,
        val corrections: List<MetadataCorrection>,
        val identities: List<SongFileIdentity>
    )
    class Preview internal constructor(
        internal val data: Data,
        val counts: Map<String, Int>, val matchedSongs: Int, val missingSongs: Int,
        val warnings: List<String>,
        private val archive: File,
        private val version: Long,
        internal val legacyEvents: Int
    ) : AutoCloseable {
        private var leases = 0
        private var closed = false

        @Synchronized internal fun acquire() {
            check(!closed) { "Backup preview is closed." }
            leases++
        }

        @Synchronized internal fun release() {
            leases--
            if (closed && leases == 0) archive.delete()
        }

        @Synchronized override fun close() {
            closed = true
            if (leases == 0) archive.delete()
        }

        internal fun forEachEvent(consume: (PlayEvent) -> Unit) =
            readEvents(archive, version, data.identities.mapTo(HashSet()) { it.songKey }, consume)
    }
    data class Result(val added: Int, val existing: Int, val warnings: List<String>)

    // Limit input even when a document provider cannot report file length.
    private class BoundedInput(input: InputStream, private val checkTokens: Boolean = false) : FilterInputStream(input) {
        private var total = 0L
        private var quoted = false
        private var escaped = false
        private var tokenBytes = 0
        private var nesting = 0

        private fun token(byte: Int) {
            if (!quoted) {
                when (byte) {
                    '['.code, '{'.code -> require(++nesting <= 12) { "Backup is nested too deeply." }
                    ']'.code, '}'.code -> require(--nesting >= 0) { "Invalid backup structure." }
                }
            }
            when {
                escaped -> escaped = false
                quoted && byte == '\\'.code -> escaped = true
                byte == '"'.code -> {
                    quoted = !quoted
                    tokenBytes = 0
                }
                !quoted && (byte <= 32 || byte == ','.code || byte == ':'.code ||
                    byte == '['.code || byte == ']'.code || byte == '{'.code || byte == '}'.code) -> tokenBytes = 0
            }
            require(++tokenBytes <= if (quoted) 3_072_002 else 128) { "Backup contains an oversized JSON token." }
        }

        private fun count(n: Int) {
            if (n > 0) total += n
            require(total <= MAX_BYTES) { "Backup exceeds this build's 1 GiB restore limit." }
        }
        override fun read(): Int = super.read().also {
            if (it >= 0) {
                count(1)
                if (checkTokens) token(it)
            }
        }
        override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also {
            count(it)
            if (checkTokens) for (index in off until off + it) token(b[index].toInt() and 0xff)
        }
    }

    private class Parser(private val reader: JsonReader, private val maxNodes: Int = 1_500_000) {
        private var nodes = 0
        private var textSize = 0

        fun metadata(): Map<String, Any?> {
            reader.beginObject()
            val fields = linkedMapOf<String, Any?>()
            while (reader.hasNext()) {
                val name = reader.nextName()
                require(name.length <= 128 && !fields.containsKey(name) && fields.size < 100) {
                    "Invalid or duplicate JSON field."
                }
                fields[name] = if (name == "playEvents") {
                    require(reader.peek() == JsonToken.BEGIN_ARRAY) { "Invalid listening events." }
                    reader.skipValue()
                    null
                } else value(1)
            }
            reader.endObject()
            return fields
        }
        fun value(depth: Int = 0): Any? {
            require(depth <= 12 && ++nodes <= maxNodes) { "Backup structure is too large." }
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
                JsonToken.STRING -> reader.nextString().also {
                    textSize += it.length
                    require(it.length <= 512_000 && textSize <= 16 * 1024 * 1024) { "Backup text is too large." }
                }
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
    private fun Map<String, Any?>.lyricsSource(version: Long): String {
        val source = str("source", 32, false)
        require(source in setOf("fetched", "embedded", "user") ||
            (version >= 9 && source == IMPORTED_LYRIC_SOURCE) ||
            (version >= 10 && source == EDITED_LYRIC_SOURCE)) { "Unknown lyrics source." }
        return source
    }

    private fun Map<String, Any?>.song(
        editedKeys: Set<String>, legacy: Boolean = false, historicalSession: Boolean = false
    ): SongRef {
        val k = str("songKey", 16_384, false)
        val t = str("title"); val a = str("artist"); val b = str("album"); val d = num("durationMs")
        require(if (legacy) k.startsWith("legacy:") && k.length > 7
            else keyPattern.matches(k) && (historicalSession || k in editedKeys ||
                SongKey.of(t, a, b, d).let { it == k || it in editedKeys })) {
            "Invalid song identity."
        }
        return SongRef(k, t, a, b, d)
    }
    private fun <T, K> List<T>.unique(label: String, key: (T) -> K): List<T> {
        require(map(key).toSet().size == size) { "Duplicate $label records in backup." }
        return this
    }

    private data class Validated(val data: Data, val counts: Map<String, Int>, val warnings: List<String>,
        val version: Long, val eventCount: Int)

    private fun openReader(file: File): JsonReader {
        val decoder = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        return JsonReader(java.io.InputStreamReader(BoundedInput(file.inputStream()), decoder)).apply { isLenient = false }
    }

    // Exercise the same validator before touching a destination.
    internal suspend fun validateGenerated(file: File) {
        validateEvents(file, readValidated(file), emptySet(), false)
    }

    private fun readValidated(file: File): Validated {
        val root = openReader(file).use { reader ->
            val value = Parser(reader).metadata()
            require(reader.peek() == JsonToken.END_DOCUMENT) { "Unexpected content after backup." }
            value
        }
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
        if (version >= 9) labels["lyricsDrafts"] = "Synchronization drafts"
        if (version >= 11) labels["lyricsSourceChoices"] = "Lyrics source choices"
        val manifest = obj(root["counts"])
        require("playEvents" in root) { "Missing listening events." }
        val eventCount = manifest.num("playEvents", max = MAX_EVENTS.toLong()).toInt()
        val counts = labels.map { (field, label) ->
            val size = if (field == "playEvents") eventCount else root.array(field).size
            require(manifest.num(field) == size.toLong()) { "Record count mismatch for $label." }
            label to size
        }.toMap()
        require(counts.values.sum() - eventCount <= MAX_ROWS) { "Too many non-listening records in this backup." }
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
            val source = row.lyricsSource(version)
            val legacy = row["legacyUri"] != null
            if (legacy) {
                row.str("legacyUri", 16_384)
                require(source == "fetched") { "Invalid legacy lyrics source." }
            }
            val s = row.song(editedKeys, legacy)
            val payload = row.str("payload", MAX_LYRICS_PAYLOAD_CHARS, false)
            val synced = row.bool("isSynced")
            require(LyricsRepository.isValidBackupPayload(payload, synced)) { "Invalid saved lyrics payload." }
            // A foreign MediaStore URI is never evidence of a local match. The
            // non-null empty flag keeps this recoverable via metadata matching.
            LyricsEntry(s.key, source, s.title, s.artist, s.album, s.durationMs, payload, synced,
                if (legacy) "" else null)
        }.unique("lyrics") { it.songKey to it.source }
        val drafts = if (version >= 9) root.array("lyricsDrafts").map { raw ->
            val row = obj(raw)
            // Earlier builds stored drafts by key without a copy of the tags.
            val noTags = row["title"] == "" && row["artist"] == "" && row["album"] == "" &&
                row["durationMs"] == 0L
            val s = row.song(editedKeys, historicalSession = noTags)
            val payload = row.str("payload", MAX_LYRICS_PAYLOAD_CHARS, false)
            require(LyricsRepository.isValidDraftPayload(payload)) { "Invalid synchronization draft." }
            LyricsEntry(s.key, LYRIC_DRAFT_SOURCE, s.title, s.artist, s.album, s.durationMs, payload, false, null)
        }.unique("synchronization draft") { it.songKey } else emptyList()
        // A choice can outlive its downloaded lyrics or refer to lyrics embedded in the file.
        val lyricsSourceChoices = if (version >= 11) root.array("lyricsSourceChoices").map { raw ->
            val row = obj(raw)
            val key = row.str("songKey", 24, false)
            require(keyPattern.matches(key)) { "Invalid lyrics source song identity." }
            LyricsSourceChoice(key, row.lyricsSource(version))
        }.unique("lyrics source choice") { it.songKey } else emptyList()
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
                require(RecentSearches.isValid(text)) { "Invalid search history." }
            }
        }
        require(searches.size <= RecentSearches.MAX_ENTRIES) { "Too many recent searches." }
        val warnings = root.array("warnings").map {
            (it as? String ?: error("Invalid backup warning.")).also { text -> require(text.length <= 4096) }
        }
        require(warnings.size <= 20) { "Too many backup warnings." }
        return Validated(Data(favorites, playlists, tracks, lyrics + drafts, lyricsSourceChoices, timing, recent,
            settings.bool("autoFetchLyrics"), settings.bool("keepLyricsScreenAwake"), searches, memories, corrections, identities),
            counts, warnings, version, eventCount)
    }

    private fun readEvent(row: Map<String, Any?>, version: Long, editedKeys: Set<String>): PlayEvent {
        // Session IDs are opaque database keys. Older writers can supply non-UUID values.
        val sessionId = if (version >= 7 && "sessionId" in row) row.str("sessionId", 128, false) else null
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
        return PlayEvent(songKey = s.key, title = s.title, artist = s.artist, album = s.album,
            durationMs = s.durationMs, startedAtMs = started, listenedMs = listened,
            completed = row.bool("completed"), sessionId = sessionId, behavior = behavior)
    }

    private fun readEvents(file: File, version: Long, editedKeys: Set<String>, consume: (PlayEvent) -> Unit) {
        openReader(file).use { reader ->
            reader.beginObject()
            while (reader.hasNext()) {
                if (reader.nextName() == "playEvents") {
                    reader.beginArray()
                    while (reader.hasNext()) consume(readEvent(obj(Parser(reader, 256).value()), version, editedKeys))
                    reader.endArray()
                    return
                }
                reader.skipValue()
            }
            error("Missing listening events.")
        }
    }

    private data class EventValidation(val legacy: Int, val matched: Int, val missing: Int)

    private suspend fun validateEvents(
        file: File, validated: Validated, libraryKeys: Set<String>, preview: Boolean
    ): EventValidation {
        val work = coroutineContext
        val indexFile = File.createTempFile("rexy-validation-", ".db", file.parentFile)
        try {
            SQLiteDatabase.openOrCreateDatabase(indexFile, null).use { index ->
                index.execSQL("CREATE TABLE sessions (id TEXT PRIMARY KEY) WITHOUT ROWID")
                index.execSQL("CREATE TABLE songs (id TEXT PRIMARY KEY) WITHOUT ROWID")
                index.beginTransaction()
                try {
                    index.compileStatement("INSERT OR IGNORE INTO sessions VALUES (?)").use { session ->
                        index.compileStatement("INSERT OR IGNORE INTO songs VALUES (?)").use { song ->
                            var matched = 0
                            var missing = 0
                            fun countKey(key: String) {
                                song.bindString(1, key)
                                if (song.executeUpdateDelete() == 0) return
                                if (key in libraryKeys) matched++ else missing++
                            }
                            if (preview) with(validated.data) {
                                favorites.forEach { countKey(it.songKey) }
                                tracks.forEach { countKey(it.songKey) }
                                lyrics.forEach { countKey(it.songKey) }
                                lyricsSourceChoices.forEach { countKey(it.songKey) }
                                timing.forEach { countKey(it.songKey) }
                                recent.forEach { countKey(it.key) }
                                memories.forEach { countKey(it.songKey) }
                                corrections.forEach { countKey(it.originalKey) }
                            }
                            var count = 0
                            var legacy = 0
                            readEvents(file, validated.version, validated.data.identities.mapTo(HashSet()) { it.songKey }) { event ->
                                work.ensureActive()
                                require(++count <= validated.eventCount) { "Listening event count does not match." }
                                if (preview) countKey(event.songKey)
                                val id = event.sessionId
                                if (id == null) legacy++ else {
                                    session.bindString(1, id)
                                    require(session.executeUpdateDelete() == 1) { "Duplicate listening session records in backup." }
                                }
                            }
                            require(count == validated.eventCount) { "Listening event count does not match." }
                            return EventValidation(legacy, matched, missing)
                        }
                    }
                } finally {
                    index.endTransaction()
                }
            }
        } finally {
            SQLiteDatabase.deleteDatabase(indexFile)
        }
    }

    suspend fun inspect(context: Context, uri: Uri): Preview {
        var unclaimedArchive: File? = null
        try {
            val preview = withContext(Dispatchers.IO) {
                // A killed process cannot dispose its preview. Keep the current process's leases intact.
                synchronized(this@RexyBackupRestorer) {
                    if (!cleanedPreviews) {
                        context.cacheDir.listFiles()?.filter {
                            it.name.startsWith("rexy-preview-") && it.extension == "json"
                        }?.forEach { it.delete() }
                        cleanedPreviews = true
                    }
                }
                val archive = File.createTempFile("rexy-preview-", ".json", context.cacheDir)
                unclaimedArchive = archive
                context.contentResolver.openInputStream(uri)?.use { input ->
                    BoundedInput(input, checkTokens = true).use { bounded ->
                        archive.outputStream().use { output ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                coroutineContext.ensureActive()
                                val length = bounded.read(buffer)
                                if (length < 0) break
                                output.write(buffer, 0, length)
                            }
                        }
                    }
                } ?: error("Could not read selected file.")
                val validated = readValidated(archive)
                val library = readLibrary(context, validated.data.identities).songs
                val events = validateEvents(archive, validated, library.keys, true)
                Preview(validated.data, validated.counts, events.matched, events.missing, validated.warnings,
                    archive, validated.version, events.legacy)
            }
            coroutineContext.ensureActive()
            return preview
        } catch (error: Throwable) {
            // The IO block can finish before cancellation prevents delivery to the caller.
            unclaimedArchive?.delete()
            throw error
        }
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
        preview.acquire()
        try {
            restoreLock.withLock {
                val app = context.applicationContext
                val data = preview.data
                // The preview leases a private snapshot across cancellation and the atomic merge.
                val dir = File(app.filesDir, "restore-safety")
                check(dir.isDirectory || dir.mkdirs()) { "Could not create safety backup folder." }
                val safety = File.createTempFile("before-restore-", ".rexybackup", dir)
                try {
                    // Export now validates with the importer before writing, then checks read-back bytes.
                    RexyBackupExporter.export(app, Uri.fromFile(safety))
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
                    val result = db.runInTransaction(Callable { merge(db, preview, library) })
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
        } finally {
            preview.release()
        }
    }

    private fun merge(db: RexyDatabase, preview: Preview, resolved: RestoreLibrary): Result {
        val data = preview.data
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
        data.lyricsSourceChoices.filter { it.songKey !in conflicts }.forEach {
            if (db.lyrics().insertSourceChoice(it) != -1L) added++ else existing++
        }
        val metadata = db.musicMetadata()
        data.corrections.filter { it.originalKey !in conflicts }.forEach {
            if (metadata.correction(it.originalKey) == null) {
                metadata.putCorrection(it)
                added++
            } else existing++
        }
        data.timing.filter { it.songKey !in conflicts }.forEach { if (db.lyricsTiming().insert(it) != -1L) added++ else existing++ }
        data.memories.filter { it.songKey !in conflicts }.forEach { if (db.memories().insert(it) != -1L) added++ else existing++ }
        val (eventsAdded, eventsExisting) = mergeListeningEvents(db, preview.legacyEvents > 0) { consume ->
            preview.forEachEvent { if (it.songKey !in conflicts) consume(it) }
        }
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
        val merged = (RecentSearches.read(context) + data.searches)
            .distinctBy { it.lowercase(Locale.ROOT) }.take(RecentSearches.MAX_ENTRIES)
        if (!RecentSearches.edit(context, merged).commit()) warnings += "Could not save recent searches."
    }
}
