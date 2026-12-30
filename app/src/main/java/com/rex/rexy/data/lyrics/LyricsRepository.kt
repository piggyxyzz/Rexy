package com.rex.rexy.data.lyrics

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.InputStream
import java.nio.ByteBuffer
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.data.local.LocalSongReader
import com.rex.rexy.data.local.LyricsEntry
import com.rex.rexy.data.local.LyricsSourceChoice
import com.rex.rexy.data.local.LegacyImport
import com.rex.rexy.data.local.RexyDatabase
import com.rex.rexy.data.local.SongKey
import com.rex.rexy.data.local.stableKey
import com.rex.rexy.data.metadata.readEmbeddedTags
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import kotlin.math.roundToLong

data class LyricLine(
    val timeMs: Long,
    val text: String
)

sealed interface LyricsResult {
    val fromLocalFile: Boolean get() = false

    data object Loading : LyricsResult

    data object ManualFetchRequired : LyricsResult

    data class Synced(
        val lines: List<LyricLine>,
        override val fromLocalFile: Boolean = false,
        internal val calibrationOrigin: String? = null
    ) : LyricsResult {
        internal val fingerprint by lazy { lyricFingerprint(lines) }
    }

    data class Plain(
        val text: String,
        override val fromLocalFile: Boolean = false
    ) : LyricsResult

    data class Unavailable(val reason: LyricsFailure) : LyricsResult
}

enum class LyricsFailure(val message: String) {
    Offline("You’re offline. Connect to the internet to try again."),
    ServiceUnavailable("The lyrics service couldn’t be reached. Try again shortly."),
    Timeout("The lyrics service took too long to respond."),
    NoMatch("No matching lyrics were found for this track."),
    Instrumental("This track is instrumental."),
    RateLimited("The lyrics service is busy. Try again in a little while."),
    LoadFailed("Something went wrong while loading lyrics. Try again.")
}

internal const val MAX_LYRICS_PAYLOAD_CHARS = 512_000
internal const val LYRIC_DRAFT_SOURCE = "draft"
internal const val IMPORTED_LYRIC_SOURCE = "imported"
internal const val EDITED_LYRIC_SOURCE = "edited"

object LyricsRepository {
    data class SavedLyricsEntry(
        val songUri: String,
        val title: String,
        val artist: String,
        val isSynced: Boolean,
        val sizeBytes: Long,
        val cacheKeys: List<String>
    )

    private const val PREFS = "rexy_lyrics"
    private const val IMPORT = "lyrics:room-v1"
    private const val FETCHED = "fetched"
    private const val USER = "user"
    private const val EMBEDDED = "embedded"
    private const val DRAFT_PREFS = "rexy_lyrics_sync_drafts"
    private const val DRAFT_IMPORT = "lyrics:sync-drafts"
    private const val LOCAL_TEXT = "fromLocalFile"
    private const val LOCAL_REVISION = "localRevision"
    private const val CALIBRATION_ORIGIN = "calibrationOrigin"
    private val otherSources = listOf(IMPORTED_LYRIC_SOURCE, EMBEDDED, FETCHED)
    private val lock = Mutex()

    private fun normalized(value: String) = SongKey.normalize(value)

    private fun matches(entry: LyricsEntry, song: LocalSong): Boolean =
        (if (entry.legacyUri != null) {
            val rawTags = entry.songKey.removePrefix("legacy:")
                .substringAfter("|").substringBeforeLast("|")
            normalized(rawTags) == normalized("${song.title}|${song.artist}")
        } else {
            normalized(entry.title) == normalized(song.title) &&
                normalized(entry.artist) == normalized(song.artist)
        }) &&
            (entry.durationMs <= 0L ||
                kotlin.math.abs(entry.durationMs - song.durationMs) <= 1000L)

    private fun resolve(entry: LyricsEntry, library: List<LocalSong>): LocalSong? {
        val candidates = library.filter { matches(entry, it) }
        // Prefer the original local URI only after validating its metadata.
        candidates.firstOrNull { it.uri.toString() == entry.legacyUri }?.let { return it }
        val exactAlbum = candidates.filter { normalized(it.album) == normalized(entry.album) }
        return exactAlbum.singleOrNull() ?: candidates.singleOrNull()
    }

    private fun LyricsEntry.forSong(song: LocalSong) = copy(
        songKey = song.stableKey,
        title = song.title,
        artist = song.artist,
        album = song.album,
        durationMs = song.durationMs,
        legacyUri = null
    )

    private fun parseLegacy(key: String, raw: String): LyricsEntry? {
        return try {
            val json = JSONObject(raw)
            val result = decode(json)
            if (result !is LyricsResult.Synced && result !is LyricsResult.Plain) return null
            val uri = key.substringBefore("|")
            val metadata = key.substringAfter("|").substringBeforeLast("|")
            // Prefer local tags in the old cache key; LRCLIB tags may differ.
            // For ambiguous delimiter-containing tags, preserve the row for recovery.
            val title = if (metadata.count { it == '|' } == 1) metadata.substringBefore("|")
                else json.optString("trackName", metadata.substringBefore("|"))
            val artist = if (metadata.count { it == '|' } == 1) metadata.substringAfter("|", "")
                else json.optString("artistName", metadata.substringAfter("|", ""))
            if (uri.isBlank() || title.isBlank() || artist.isBlank()) return null
            LyricsEntry(
                songKey = "legacy:$key",
                source = FETCHED,
                title = title,
                artist = artist,
                album = json.optString("albumName", "Unknown album"),
                durationMs = key.substringAfterLast("|").toLongOrNull() ?: 0L,
                payload = raw,
                isSynced = result is LyricsResult.Synced,
                legacyUri = uri
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun readLibrary(context: Context): List<LocalSong> = try {
        LocalSongReader.read(context)
    } catch (e: Exception) {
        android.util.Log.w("RexyLyrics", "Library unavailable for lyrics migration", e)
        emptyList()
    }

    // All callers use the IO dispatcher and the mutex. Import is atomic; old
    // preferences are retained as a recovery copy, never read after import.
    private fun database(context: Context, knownLibrary: List<LocalSong>? = null): RexyDatabase {
        val db = RexyDatabase.create(context)
        if (db.collections().importCount(IMPORT) == 0) {
            val library = knownLibrary ?: readLibrary(context)
            val old = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .all.entries.sortedBy { it.key }
                .mapNotNull { (key, value) -> (value as? String)?.let { parseLegacy(key, it) } }
            db.runInTransaction(Runnable {
                if (db.collections().importCount(IMPORT) == 0) {
                    old.forEach { entry -> db.lyrics().insert(entry) }
                    reconcile(db, library)
                    db.collections().markImported(LegacyImport(IMPORT))
                }
            })
        }
        if (db.collections().importCount(DRAFT_IMPORT) == 0) {
            val old = context.getSharedPreferences(DRAFT_PREFS, Context.MODE_PRIVATE).all
            db.runInTransaction(Runnable {
                if (db.collections().importCount(DRAFT_IMPORT) == 0) {
                    old.forEach { (key, value) ->
                        val raw = value as? String ?: return@forEach
                        if (key.matches(Regex("[0-9a-f]{24}")) && isValidDraftPayload(raw, bounded = false)) {
                            db.lyrics().insert(LyricsEntry(key, LYRIC_DRAFT_SOURCE, "", "", "", 0L, raw, false, null))
                        }
                    }
                    db.collections().markImported(LegacyImport(DRAFT_IMPORT))
                }
            })
        }
        return db
    }

    private fun reconcile(db: RexyDatabase, library: List<LocalSong>) {
        if (library.isEmpty()) return
        val dao = db.lyrics()
        // Prefer a synced copy if old preferences held several versions.
        dao.unresolved().sortedWith(compareByDescending<LyricsEntry> { it.isSynced }
            .thenBy { it.songKey }).forEach { entry ->
            val song = resolve(entry, library) ?: return@forEach
            val existing = dao.forSong(song.stableKey).firstOrNull { it.source == FETCHED }
            if (existing == null) {
                dao.insert(entry.forSong(song))
            }
            // Other versions remain in the original preferences recovery copy.
            // Do not keep active duplicates that could resurrect after deletion.
            dao.removeDownloaded(entry.songKey)
        }
    }

    private fun canonicalSong(context: Context, song: LocalSong): LocalSong? {
        val current = try {
            LocalSongReader.readById(context, song.id)
        } catch (_: Exception) {
            null
        }
        return current?.takeIf {
            it.uri == song.uri && it.stableKey == song.stableKey
        }
    }

    private fun decodeEntry(source: String, raw: String): LyricsResult? = try {
        val payload = JSONObject(raw)
        val result = decode(payload, fromLocalFile = source == EMBEDDED || source == IMPORTED_LYRIC_SOURCE ||
            ((source == USER || source == EDITED_LYRIC_SOURCE) && payload.optBoolean(LOCAL_TEXT)))
        when (result) {
            is LyricsResult.Synced -> if (source == EDITED_LYRIC_SOURCE) {
                result.copy(calibrationOrigin = payload.optString(CALIBRATION_ORIGIN)
                    .takeIf { it.length == 64 && it.all { c -> c in '0'..'9' || c in 'a'..'f' } })
            } else result
            is LyricsResult.Plain -> result
            else -> null
        }
    } catch (_: Exception) { null }

    internal suspend fun availableSources(context: Context, song: LocalSong): Map<String, LyricsResult> =
        withContext(Dispatchers.IO) { sources(context, song, canonicalSong(context, song)).toMap() }

    internal suspend fun selectSource(context: Context, song: LocalSong, source: String) =
        withContext(Dispatchers.IO) {
            require(source == USER || source == EDITED_LYRIC_SOURCE || source in otherSources)
            lock.withLock {
                database(context).lyrics().putSourceChoice(LyricsSourceChoice(song.stableKey, source))
            }
        }

    private suspend fun sources(
        context: Context, song: LocalSong, canonical: LocalSong?, preferred: String? = null
    ): Sequence<Pair<String, LyricsResult>> {
        val rows = lock.withLock {
            canonical?.let { database(context).lyrics().forSong(it.stableKey) }.orEmpty()
        }.associateBy { it.source }
        return sourceOrder(preferred) { rows[it]?.payload }.asSequence().mapNotNull { source ->
            val localFile = canonical ?: song.takeUnless { it.uri.authority == "media" }
            val result = (if (source == EMBEDDED && localFile != null) embeddedLyrics(context, localFile) else null)
                ?: rows[source]?.let { decodeEntry(source, it.payload) }
            result?.let { source to it }
        }
    }

    private fun sourceOrder(preferred: String?, payload: (String) -> String?): List<String> {
        val localSources = listOf(EDITED_LYRIC_SOURCE, USER)
            .sortedByDescending { localRevision(payload(it)) }
        val ordered = localSources + otherSources
        return if (preferred != null && preferred in ordered) {
            listOf(preferred) + (ordered - preferred)
        } else ordered
    }

    internal fun storedLyricsChanges(context: Context, library: List<LocalSong>) = flow {
        val db = lock.withLock { database(context, library) }
        var previous: Long? = null
        db.invalidationTracker.createFlow("lyrics_entries", "lyrics_source_choices").collect { tables ->
            val revision = db.searchableLyricsRevision()
            if (revision != previous || "lyrics_source_choices" in tables) emit(Unit)
            previous = revision
        }
    }.flowOn(Dispatchers.IO)

    internal suspend fun readStoredLyrics(
        context: Context,
        library: List<LocalSong>,
        consume: (LocalSong, LyricsResult) -> Unit
    ) = withContext(Dispatchers.IO) {
        val db = RexyDatabase.create(context)
        lock.withLock {
            // Older downloads can become resolvable when the library or a backup arrives.
            if (db.lyrics().hasUnresolvedDownloads()) {
                db.runInTransaction(Runnable { reconcile(db, library) })
            }
        }
        val storedKeys = db.lyrics().storedSongKeys().toHashSet()
        if (storedKeys.isEmpty()) return@withContext
        val songsByKey = HashMap<String, LocalSong>()
        library.forEach { song ->
            ensureActive()
            val key = song.stableKey
            if (key in storedKeys) songsByKey.putIfAbsent(key, song)
        }
        // Bound the amount of raw JSON held while indexing unusually large lyrics libraries.
        for (batch in songsByKey.keys.asSequence().chunked(32)) {
            ensureActive()
            for ((key, sources) in db.lyrics().storedSources(batch).groupBy { it.songKey }) {
                ensureActive()
                val payloads = sources.associate { it.source to it.payload }
                val result = sourceOrder(sources.first().preferred) { payloads[it] }
                    .firstNotNullOfOrNull { source -> payloads[source]?.let { decodeEntry(source, it) } }
                if (result != null) consume(songsByKey.getValue(key), result)
            }
        }
    }

    internal suspend fun importFile(context: Context, song: LocalSong, uri: Uri): LyricsResult =
        withContext(Dispatchers.IO) {
            val resolver = context.contentResolver
            val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null }
            val extension = name?.substringAfterLast('.', "")?.lowercase()
            require(extension == "lrc" || extension == "txt" ||
                (extension.isNullOrEmpty() && resolver.getType(uri) == "text/plain")) {
                "Choose an LRC or TXT file."
            }
            val text = resolver.openInputStream(uri)?.use { decodeLyricFile(it.readBoundedLyrics { ensureActive() }) }
                ?: error("Couldn’t open lyrics file.")
            saveImportedLyrics(context, song, text, extension == "lrc")
        }

    internal suspend fun importText(context: Context, song: LocalSong, text: String): LyricsResult =
        withContext(Dispatchers.IO) {
            require(text.length <= MAX_LYRICS_PAYLOAD_CHARS) { "Lyrics are too large to import." }
            val normalized = text.removePrefix("\uFEFF")
            saveImportedLyrics(context, song, normalized, timestamp.containsMatchIn(normalized))
        }

    private suspend fun saveImportedLyrics(
        context: Context, song: LocalSong, text: String, lrc: Boolean
    ): LyricsResult {
        val raw = importedLyricPayload(text, lrc)
        val result = decode(JSONObject(raw), fromLocalFile = true)
        val synced = result is LyricsResult.Synced
        require(isValidBackupPayload(raw, synced)) { "Lyrics are too large or invalid." }
        lock.withLock {
            val current = canonicalSong(context, song) ?: error("Song is unavailable.")
            database(context).lyrics().put(current.lyricEntry(IMPORTED_LYRIC_SOURCE, raw, synced))
        }
        return result
    }

    private fun LocalSong.lyricEntry(source: String, raw: String, synced: Boolean = false) =
        LyricsEntry(stableKey, source, title, artist, album, durationMs, raw, synced, null)

    // Include old lyrics even if the user has never opened the Lyrics screen.
    suspend fun prepareForBackup(context: Context) = withContext(Dispatchers.IO) {
        lock.withLock {
            val db = database(context)
            if (db.lyrics().unresolved().isNotEmpty()) {
                val library = readLibrary(context)
                db.runInTransaction(Runnable { reconcile(db, library) })
            }
        }
    }

    suspend fun savedEntries(context: Context): List<SavedLyricsEntry> =
        withContext(Dispatchers.IO) {
            lock.withLock {
                val db = database(context)
                if (db.lyrics().unresolved().isNotEmpty()) {
                    val library = readLibrary(context)
                    db.runInTransaction(Runnable { reconcile(db, library) })
                }
                val library = if (db.songFileIdentities().all().isEmpty()) emptyMap() else readLibrary(context).groupBy { it.stableKey }
                db.lyrics().downloadedMetadata().map { entry ->
                    val song = library[entry.songKey]?.singleOrNull()
                    SavedLyricsEntry(
                        songUri = entry.songKey,
                        title = song?.displayTitle ?: entry.title,
                        artist = song?.displayArtist ?: entry.artist,
                        isSynced = entry.isSynced,
                        sizeBytes = entry.sizeBytes,
                        cacheKeys = listOf(entry.songKey)
                    )
                }.sortedBy { it.title.lowercase() }
            }
        }

    suspend fun deleteSavedLyrics(context: Context, entry: SavedLyricsEntry) =
        withContext(Dispatchers.IO) {
            lock.withLock {
                val db = database(context)
                db.runInTransaction(Runnable {
                    entry.cacheKeys.forEach { db.lyrics().removeDownloaded(it) }
                })
            }
        }

    suspend fun clearSavedLyrics(context: Context) = withContext(Dispatchers.IO) {
        lock.withLock {
            database(context).lyrics().clearDownloaded()
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
        }
    }

    internal suspend fun readSyncDraft(context: Context, song: LocalSong): LyricsSyncDraft? =
        withContext(Dispatchers.IO) {
            lock.withLock {
                val current = canonicalSong(context, song) ?: error("Song is unavailable.")
                database(context).lyrics().forSong(current.stableKey)
                    .firstOrNull { it.source == LYRIC_DRAFT_SOURCE }
                    ?.let { decodeDraft(it.payload) }
            }
        }

    internal suspend fun keepSyncDraft(context: Context, song: LocalSong, draft: LyricsSyncDraft) =
        withContext(Dispatchers.IO) {
            lock.withLock {
                val current = canonicalSong(context, song) ?: error("Song is unavailable.")
                val texts = org.json.JSONArray()
                val times = org.json.JSONArray()
                draft.text.forEach { texts.put(it) }
                draft.times.forEach { times.put(it ?: JSONObject.NULL) }
                val raw = JSONObject().put("text", texts).put("times", times)
                    .put(LOCAL_TEXT, draft.fromLocalFile).toString()
                require(raw.length <= MAX_LYRICS_PAYLOAD_CHARS) { "Draft is too large to save." }
                database(context).lyrics().put(current.lyricEntry(LYRIC_DRAFT_SOURCE, raw))
            }
        }

    internal suspend fun discardSyncDraft(context: Context, song: LocalSong) =
        withContext(Dispatchers.IO) {
            lock.withLock {
                val current = canonicalSong(context, song) ?: error("Song is unavailable.")
                database(context).lyrics().removeDraft(current.stableKey)
            }
        }

    private fun decodeDraft(raw: String): LyricsSyncDraft {
        val json = JSONObject(raw)
        val texts = json.getJSONArray("text")
        val times = json.getJSONArray("times")
        require(texts.length() == times.length() && texts.length() in 1..2000)
        return LyricsSyncDraft(
            List(texts.length()) { texts.get(it) as String },
            List(times.length()) { index ->
                if (times.isNull(index)) null else when (val time = times.get(index)) {
                    is Int -> time.toLong()
                    is Long -> time
                    else -> error("Invalid draft timestamp.")
                }
            },
            fromLocalFile = json.optBoolean(LOCAL_TEXT)
        )
    }

    internal fun isValidDraftPayload(raw: String, bounded: Boolean = true): Boolean =
        (!bounded || raw.length <= MAX_LYRICS_PAYLOAD_CHARS) &&
            runCatching { decodeDraft(raw) }.isSuccess

    // A new local correction or manually synchronized version becomes the preferred
    // version, without deleting the other sources.
    private fun localRevision(payload: String?): Long = runCatching {
        JSONObject(payload ?: return 0L).optLong(LOCAL_REVISION).coerceIn(0L, Long.MAX_VALUE - 1)
    }.getOrDefault(0L)

    private fun nextLocalRevision(rows: List<LyricsEntry>): Long =
        (rows.filter { it.source == USER || it.source == EDITED_LYRIC_SOURCE }
            .maxOfOrNull { localRevision(it.payload) } ?: 0L) + 1L

    internal suspend fun saveEditedLyrics(
        context: Context,
        song: LocalSong,
        base: LyricsResult,
        text: List<String>,
        calibration: LyricsCalibration? = null
    ): LyricsResult = withContext(Dispatchers.IO) {
        lock.withLock {
            val current = canonicalSong(context, song) ?: error("Song is unavailable.")
            require(text.sumOf { it.length.toLong() } <= MAX_LYRICS_PAYLOAD_CHARS) {
                "Lyrics are too large to save."
            }
            val db = database(context)
            val payload = JSONObject()
                .put(LOCAL_TEXT, base.fromLocalFile)
                .put(LOCAL_REVISION, nextLocalRevision(db.lyrics().forSong(current.stableKey)))
            val synced = base is LyricsResult.Synced
            when (base) {
                is LyricsResult.Synced -> {
                    require(text.size == base.lines.size) { "Keep the existing synchronized lines." }
                    val lines = base.lines.zip(text).map { (line, replacement) ->
                        require(replacement.none { it == '\n' || it == '\r' } &&
                            line.text.isBlank() == replacement.isBlank()) {
                            "Keep each synchronized lyric on its original line."
                        }
                        line.copy(text = if (line.text.isBlank()) line.text else replacement.trim())
                    }
                    val lrc = encodeLrc(lines)
                    // Reject timestamp tags, offset tags or duplicate lines that would
                    // change the original timing when parsed again.
                    require(parseLrc(lrc) == lines) { "Edits must preserve every original timestamp and line." }
                    payload.put("syncedLyrics", lrc)
                        .put("plainLyrics", lines.joinToString("\n") { it.text })
                        .put(CALIBRATION_ORIGIN,
                            calibration?.takeIf { it.matches(base, current.durationMs) }?.fingerprint
                                ?: base.calibrationOrigin ?: base.fingerprint)
                }
                is LyricsResult.Plain -> {
                    require(text.size == 1 && text.single().isNotBlank()) { "Enter some lyrics." }
                    payload.put("plainLyrics", text.single())
                }
                else -> error("Get lyrics before editing them.")
            }
            val raw = payload.toString()
            require(isValidBackupPayload(raw, synced)) { "Lyrics are too large or invalid." }
            val entry = current.lyricEntry(EDITED_LYRIC_SOURCE, raw, synced)
            val result = requireNotNull(decodeEntry(entry.source, entry.payload))
            db.runInTransaction(Runnable {
                db.lyrics().put(entry)
                db.lyrics().putSourceChoice(LyricsSourceChoice(current.stableKey, EDITED_LYRIC_SOURCE))
            })
            result
        }
    }

    internal suspend fun saveUserSync(context: Context, song: LocalSong, draft: LyricsSyncDraft): LyricsResult.Synced =
        withContext(Dispatchers.IO) {
            // Migrate old timing before resetting it, so an old offset cannot reappear.
            LyricsTimingStore.prepare(context)
            lock.withLock {
                val current = canonicalSong(context, song) ?: error("Song is unavailable.")
                val lines = draft.lines()
                require(lines.all { it.timeMs <= current.durationMs }) { "A timestamp exceeds the song duration." }
                val db = database(context)
                val raw = JSONObject().put("syncedLyrics", encodeLrc(lines))
                    .put("plainLyrics", draft.text.joinToString("\n"))
                    .put(LOCAL_TEXT, draft.fromLocalFile)
                    .put(LOCAL_REVISION, nextLocalRevision(db.lyrics().forSong(current.stableKey))).toString()
                require(isValidBackupPayload(raw, true)) { "Lyrics are too large or invalid." }
                db.runInTransaction(Runnable {
                    // User-authored timing is absolute. Reset the separate adjustment
                    // atomically; downloaded/embedded lyric rows are untouched.
                    db.lyrics().put(current.lyricEntry(USER, raw, synced = true))
                    db.lyrics().putSourceChoice(LyricsSourceChoice(current.stableKey, USER))
                    db.lyrics().removeDraft(current.stableKey)
                    db.lyricsTiming().put(com.rex.rexy.data.local.LyricsTimingEntry(current.stableKey, 0))
                })
                LyricsResult.Synced(lines, draft.fromLocalFile)
            }
        }

    private val timestamp = Regex(
        """\[(\d+):(\d{1,2})(?:[.:](\d{1,3}))?]"""
    )

    internal fun withoutTimestamps(text: String): String = timestamp.replace(text, "")

    private val offsetPattern = Regex(
        """\[offset:([+-]?\d+)]""",
        RegexOption.IGNORE_CASE
    )

    fun parseLrc(lrc: String): List<LyricLine> {
        val offset = offsetPattern.find(lrc)
            ?.groupValues?.get(1)
            ?.toLongOrNull() ?: 0L

        return lrc.lineSequence()
            .flatMap { line ->
                val text = withoutTimestamps(line).trim()

                timestamp.findAll(line).mapNotNull { match ->
                    val minutes = match.groupValues[1].toLongOrNull()
                        ?.takeIf { it <= Long.MAX_VALUE / 60_000L - 2L }
                        ?: return@mapNotNull null
                    val seconds = match.groupValues[2].toLong()

                    val milliseconds = match.groupValues[3]
                        .padEnd(3, '0')
                        .take(3)
                        .toLongOrNull() ?: 0L

                    val time = minutes * 60_000L + seconds * 1_000L + milliseconds
                    val adjusted = if (offset < 0 && time > Long.MAX_VALUE + offset) Long.MAX_VALUE
                        else (time - offset).coerceAtLeast(0L)
                    LyricLine(adjusted, text)
                }
            }
            .distinct()
            .sortedBy { it.timeMs }
            .toList()
    }

    internal fun isValidBackupPayload(raw: String, isSynced: Boolean): Boolean = try {
        raw.length <= MAX_LYRICS_PAYLOAD_CHARS && when (decode(JSONObject(raw))) {
            is LyricsResult.Synced -> isSynced
            is LyricsResult.Plain -> !isSynced
            else -> false
        }
    } catch (_: Exception) { false }

    private fun decode(json: JSONObject, fromLocalFile: Boolean = false): LyricsResult {
        if (json.optBoolean("instrumental")) {
            return LyricsResult.Unavailable(LyricsFailure.Instrumental)
        }

        val synced = if (json.isNull("syncedLyrics")) {
            ""
        } else {
            json.optString("syncedLyrics")
        }

        val lines = parseLrc(synced)

        if (lines.any { it.text.isNotBlank() }) {
            return LyricsResult.Synced(lines, fromLocalFile)
        }

        val plain = if (json.isNull("plainLyrics")) {
            ""
        } else {
            json.optString("plainLyrics")
        }

        if (plain.isNotBlank()) {
            return LyricsResult.Plain(plain, fromLocalFile)
        }

        return LyricsResult.Unavailable(LyricsFailure.NoMatch)
    }

    private fun embeddedLyrics(context: Context, song: LocalSong): LyricsResult? {
        val tags = try {
            readEmbeddedTags(context, song.uri)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return null
        }
        val synced = tags["SYNCEDLYRICS"]?.firstOrNull { it.isNotBlank() && it.length <= MAX_LYRICS_PAYLOAD_CHARS }
        val plain = tags["LYRICS"]?.firstOrNull { it.isNotBlank() && it.length <= MAX_LYRICS_PAYLOAD_CHARS }
        if (synced == null && plain == null) return null
        return decode(JSONObject().put("syncedLyrics", synced ?: plain).put("plainLyrics", plain), fromLocalFile = true)
            .takeIf { it is LyricsResult.Synced || it is LyricsResult.Plain }
    }

    suspend fun load(
        context: Context,
        song: LocalSong,
        durationMs: Long,
        forceRefresh: Boolean = false,
        allowNetwork: Boolean
    ): LyricsResult = withContext(Dispatchers.IO) {

        val canonical = canonicalSong(context, song)
        val preferred = lock.withLock {
            val db = database(context)
            if (canonical != null && db.lyrics().unresolved().any { matches(it, canonical) }) {
                val library = readLibrary(context)
                db.runInTransaction(Runnable { reconcile(db, library) })
            }
            db.lyrics().sourceChoice(song.stableKey)
        }
        if (!forceRefresh || !allowNetwork) {
            sources(context, song, canonical, preferred).firstOrNull()?.let { return@withContext it.second }
        }

        // Cached lyrics are available in both fetching modes.
        if (!allowNetwork) {
            return@withContext LyricsResult.ManualFetchRequired
        }

        if (!context.hasLyricsNetwork()) {
            return@withContext LyricsResult.Unavailable(LyricsFailure.Offline)
        }

        val request = Uri.parse(
            "https://lrclib.net/api/get"
        ).buildUpon()
            .appendQueryParameter("track_name", song.displayTitle)
            .appendQueryParameter("artist_name", song.displayArtist)
            .apply {
                if (song.album != "Unknown album") {
                    appendQueryParameter("album_name", song.album)
                }

                if (durationMs > 0L) {
                    appendQueryParameter(
                        "duration",
                        (durationMs / 1000.0)
                            .roundToLong()
                            .toString()
                    )
                }
            }
            .build()

        var connection: HttpURLConnection? = null

        try {
            ensureActive()
            val http = URL(request.toString())
                .openConnection() as HttpURLConnection

            connection = http

            http.requestMethod = "GET"
            http.instanceFollowRedirects = false
            http.connectTimeout = 8_000
            http.readTimeout = 8_000
            http.setRequestProperty(
                "User-Agent",
                "Rexy/0.1 (Android music player)"
            )
            http.setRequestProperty(
                "Accept",
                "application/json"
            )

            val status = http.responseCode
            if (status != HttpURLConnection.HTTP_OK) {
                android.util.Log.w("RexyLyrics", "LRCLIB returned HTTP $status")
                return@withContext LyricsResult.Unavailable(lyricsHttpFailure(status))
            }

            val body = http.inputStream.use {
                it.readBoundedLyrics { ensureActive() }.toString(Charsets.UTF_8)
            }

            val payload = JSONObject(body)
            val result = decode(payload)
            if (result is LyricsResult.Synced || result is LyricsResult.Plain) {
                val synced = result is LyricsResult.Synced
                require(isValidBackupPayload(body, synced)) { "Lyrics are too large or invalid." }
                if (canonical != null) {
                    lock.withLock {
                        database(context).lyrics().put(canonical.lyricEntry(FETCHED, body, synced))
                    }
                }
                if (preferred != null && preferred != FETCHED) {
                    val selected = sources(context, song, canonical, preferred).firstOrNull()
                    if (selected?.first == preferred) return@withContext selected.second
                }
            }
            result
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ensureActive()
            android.util.Log.w("RexyLyrics", "LRCLIB request failed: ${e.javaClass.simpleName}")
            LyricsResult.Unavailable(
                when {
                    e is IOException && !context.hasLyricsNetwork() -> LyricsFailure.Offline
                    e is SocketTimeoutException -> LyricsFailure.Timeout
                    e is IOException -> LyricsFailure.ServiceUnavailable
                    else -> LyricsFailure.LoadFailed
                }
            )
        } finally {
            connection?.disconnect()
        }
    }
}

internal fun lyricsHttpFailure(status: Int): LyricsFailure = when (status) {
    404 -> LyricsFailure.NoMatch
    408, 504 -> LyricsFailure.Timeout
    429 -> LyricsFailure.RateLimited
    else -> LyricsFailure.ServiceUnavailable
}

internal fun InputStream.readBoundedLyrics(checkActive: () -> Unit = {}): ByteArray {
    val output = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) {
        checkActive()
        val count = read(buffer, 0, minOf(buffer.size, MAX_LYRICS_PAYLOAD_CHARS - output.size() + 1))
        if (count == -1) return output.toByteArray()
        require(output.size() + count <= MAX_LYRICS_PAYLOAD_CHARS) { "Lyrics file or response is too large." }
        output.write(buffer, 0, count)
    }
}

internal fun decodeLyricFile(bytes: ByteArray): String {
    val charset = when {
        bytes.size >= 2 && bytes[0] == 0xff.toByte() && bytes[1] == 0xfe.toByte() -> Charsets.UTF_16LE
        bytes.size >= 2 && bytes[0] == 0xfe.toByte() && bytes[1] == 0xff.toByte() -> Charsets.UTF_16BE
        else -> Charsets.UTF_8
    }
    return charset.newDecoder().decode(ByteBuffer.wrap(bytes)).toString().removePrefix("\uFEFF")
}

internal fun importedLyricPayload(text: String, lrc: Boolean): String {
    require(text.isNotBlank() && text.none { it.isISOControl() && it !in "\t\r\n" }) {
        "Choose a non-empty text lyrics file."
    }
    if (lrc) {
        require(LyricsRepository.parseLrc(text).any { it.text.isNotBlank() }) {
            "This LRC file has no timestamped lyrics."
        }
    }
    return JSONObject().put(if (lrc) "syncedLyrics" else "plainLyrics", text).toString()
}
