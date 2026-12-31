package com.rex.rexy.data.local

import android.content.Context
import android.net.Uri
import androidx.room.Dao
import androidx.room.Embedded
import com.rex.rexy.data.lyrics.LyricsCalibration
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RawQuery
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update
import androidx.room.migration.Migration
import com.rex.rexy.data.metadata.MusicMetadataDao
import com.rex.rexy.data.metadata.MusicMetadataEntry
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteQuery
import kotlinx.coroutines.flow.Flow

@Entity(
    tableName = "music_collections",
    primaryKeys = ["collection", "uri"],
    indices = [
        Index(value = ["collection", "sortOrder"])
    ]
)
data class MusicCollectionEntry(
    val collection: String,
    val uri: String,
    val id: Long,
    val title: String,
    val artist: String,
    val durationMs: Long,
    val album: String,
    val albumId: Long,
    val sortOrder: Long
) {
    fun toLocalSong(): LocalSong {
        return LocalSong(
            id = id,
            title = title,
            artist = artist,
            durationMs = durationMs,
            uri = Uri.parse(uri),
            album = album,
            albumId = albumId,
            persistentKey = uri.removePrefix("rexy://song/").takeIf { uri.startsWith("rexy://song/") }
        )
    }

    companion object {
        fun fromSong(
            collection: String,
            song: LocalSong,
            sortOrder: Long
        ): MusicCollectionEntry {
            return MusicCollectionEntry(
                collection = collection,
                uri = song.uri.toString(),
                id = song.id,
                title = song.title,
                artist = song.artist,
                durationMs = song.durationMs,
                album = song.album,
                albumId = song.albumId,
                sortOrder = sortOrder
            )
        }
    }
}

// Portable identity; device-specific playback URIs are resolved from the library.
@Entity(tableName = "favorite_entries")
data class FavoriteEntry(
    @PrimaryKey val songKey: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val sortOrder: Long,
    val legacy: Boolean
) {
    companion object {
        fun fromSong(song: LocalSong, sortOrder: Long, legacy: Boolean = false) =
            FavoriteEntry(song.stableKey, song.title, song.artist, song.album,
                song.durationMs, sortOrder, legacy)
    }
}

@Dao
interface FavoriteDao {
    @Query("SELECT * FROM favorite_entries ORDER BY sortOrder DESC, songKey ASC")
    fun readAll(): List<FavoriteEntry>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    fun insert(entry: FavoriteEntry): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun put(entry: FavoriteEntry)

    @Query("DELETE FROM favorite_entries WHERE songKey = :songKey")
    fun remove(songKey: String)

    @Query("SELECT COALESCE(MAX(sortOrder), 0) FROM favorite_entries")
    fun highestOrder(): Long
}

@Entity(tableName = "legacy_imports")
data class LegacyImport(
    @PrimaryKey val name: String
)

@Dao
interface MusicCollectionDao {

    @Query(
        """
        SELECT * FROM music_collections
        WHERE collection = :collection
        ORDER BY sortOrder DESC
        """
    )
    fun readCollection(
        collection: String
    ): List<MusicCollectionEntry>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun put(entry: MusicCollectionEntry)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    fun importEntries(entries: List<MusicCollectionEntry>)

    @Query(
        """
        DELETE FROM music_collections
        WHERE collection = :collection AND uri = :uri
        """
    )
    fun remove(collection: String, uri: String)

    @Query(
        """
        SELECT COALESCE(MAX(sortOrder), 0)
        FROM music_collections
        WHERE collection = :collection
        """
    )
    fun highestOrder(collection: String): Long

    @Query(
        """
        DELETE FROM music_collections
        WHERE collection = :collection
        AND uri NOT IN (
            SELECT uri FROM music_collections
            WHERE collection = :collection
            ORDER BY sortOrder DESC
            LIMIT :limit
        )
        """
    )
    fun trim(collection: String, limit: Int)

    @Query(
        """
        SELECT COUNT(*) FROM legacy_imports
        WHERE name = :name
        """
    )
    fun importCount(name: String): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    fun markImported(entry: LegacyImport)
}

@Entity(tableName = "playback_queue")
data class PlaybackQueueEntry(
    @PrimaryKey val queueIndex: Int,
    val mediaId: String,
    val uri: String,
    val title: String,
    val artist: String,
    val songKey: String? = null,
    val mediaVolume: String? = null
)

@Entity(tableName = "playback_checkpoint")
data class PlaybackCheckpoint(
    @PrimaryKey val id: Int = 1,
    val currentIndex: Int,
    val positionMs: Long
)

@Dao
interface PlaybackPersistenceDao {
    @Query("SELECT * FROM playback_queue ORDER BY queueIndex ASC")
    fun readQueue(): List<PlaybackQueueEntry>

    @Query("UPDATE playback_queue SET songKey = :key WHERE uri = :uri AND songKey IS NULL")
    fun identifyEditedTrack(uri: String, key: String)

    @Query("DELETE FROM playback_queue")
    fun clearQueue()

    @Query("DELETE FROM playback_queue WHERE queueIndex >= :size")
    fun removeTail(size: Int)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun putQueue(entries: List<PlaybackQueueEntry>)

    @Query("SELECT * FROM playback_checkpoint WHERE id = 1")
    fun readCheckpoint(): PlaybackCheckpoint?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun putCheckpoint(checkpoint: PlaybackCheckpoint)
}

@Entity(
    tableName = "play_events",
    indices = [
        Index(value = ["songKey"]),
        Index(value = ["startedAtMs", "id"]),
        Index(value = ["sessionId"], unique = true),
        Index(value = ["songKey", "startedAtMs", "sessionId"])
    ]
)
data class PlayEvent(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val songKey: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val startedAtMs: Long,
    val listenedMs: Long,
    val completed: Boolean,
    val sessionId: String? = null,
    @Embedded(prefix = "behavior_") val behavior: ListeningBehavior? = null
)

data class MostPlayedRank(val songKey: String, val oldestStartedAtMs: Long)

internal const val LISTENING_SUMMARIES_PROJECTION = """
        SELECT songKey, COUNT(*) AS recordedSessionCount, SUM(listenedMs) AS totalListenedMs,
            SUM(CASE WHEN ${ListeningRules.MEANINGFUL_SQL} THEN 1 ELSE 0 END) AS meaningfulPlayCount,
            SUM(CASE WHEN listenedMs < ${ListeningRules.SAMPLE_LIMIT_MS} THEN 1 ELSE 0 END) AS sampleCount,
            SUM(CASE WHEN listenedMs >= ${ListeningRules.SAMPLE_LIMIT_MS}
                AND NOT ${ListeningRules.MEANINGFUL_SQL} THEN 1 ELSE 0 END) AS partialCount,
            MAX(COALESCE(behavior_lastMeaningfulAtMs, startedAtMs)) AS lastExposureAtMs,
            MAX(CASE WHEN ${ListeningRules.MEANINGFUL_SQL}
                THEN behavior_lastMeaningfulAtMs END) AS lastMeaningfulListenAtMs,
            MAX(CASE WHEN ${ListeningRules.MEANINGFUL_SQL} THEN startedAtMs END) AS lastMeaningfulStartedAtMs,
            MAX(CASE WHEN ${ListeningRules.RECOMMENDATION_EXPOSURE_SQL}
                THEN startedAtMs END) AS lastRecommendationExposureStartedAtMs,
            MAX(behavior_uniqueHeardMs) AS maxSessionCoverageMs,
            SUM(behavior_startReason = 'MANUAL_SELECTION') AS manualSelectionCount,
            SUM(behavior_startReason = 'MANUAL_REPLAY') AS manualReplayCount,
            SUM(CASE WHEN behavior_endReason IS NOT NULL THEN behavior_endReason = 'MANUAL_SKIP'
                WHEN completed = 1 THEN 0 END) AS manualSkipCount,
            SUM(CASE WHEN ${ListeningRules.NATURAL_COMPLETION_SQL} THEN 1
                WHEN behavior_endReason IS NOT NULL THEN 0 END) AS naturalCompletionCount
        FROM play_events
        """

private const val LISTENING_SUMMARIES_SQL = LISTENING_SUMMARIES_PROJECTION +
    " WHERE ${ListeningRules.RECORDED_SQL} AND ${ListeningRules.NOT_FUTURE_SQL} GROUP BY songKey"

@Dao
interface PlayEventDao {

    @Query("SELECT * FROM play_events ORDER BY startedAtMs ASC, id ASC")
    fun readAllForBackup(): List<PlayEvent>


    @Insert
    fun insert(event: PlayEvent): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    fun insertSession(event: PlayEvent): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    fun insertSessions(events: List<PlayEvent>): List<Long>

    @Query("SELECT EXISTS(SELECT 1 FROM play_events WHERE sessionId = :sessionId)")
    fun containsSession(sessionId: String): Boolean

    @Query("SELECT * FROM play_events WHERE sessionId IN (:sessionIds)")
    fun findSessions(sessionIds: List<String>): List<PlayEvent>

    @Query("SELECT EXISTS(SELECT 1 FROM play_events WHERE sessionId IS NULL)")
    fun hasLegacySessions(): Boolean

    @Query("SELECT COALESCE(MAX(id), 0) FROM play_events")
    fun lastEventId(): Long

    @RawQuery
    fun findRestoreMatch(query: SupportSQLiteQuery): Long?

    @Query("""
        SELECT * FROM play_events
        WHERE startedAtMs = :started AND id > :id
        ORDER BY id LIMIT :limit
    """)
    fun backupPageAt(started: Long, id: Long, limit: Int): List<PlayEvent>

    @Query("""
        SELECT * FROM play_events
        WHERE startedAtMs > :started
        ORDER BY startedAtMs, id LIMIT :limit
    """)
    fun backupPageAfter(started: Long, limit: Int): List<PlayEvent>

    // The original merge matches exactly these historical fields, independent of behavior.
    @Query("""
        SELECT * FROM play_events
        WHERE sessionId IS NULL AND songKey = :songKey AND title = :title
          AND artist = :artist AND album = :album AND durationMs = :durationMs
          AND startedAtMs = :startedAtMs AND listenedMs = :listenedMs AND completed = :completed
        ORDER BY id ASC LIMIT 1
    """)
    fun findLegacySession(songKey: String, title: String, artist: String, album: String,
        durationMs: Long, startedAtMs: Long, listenedMs: Long, completed: Boolean): PlayEvent?

    @Update
    fun updateSession(event: PlayEvent)

    @Query(LISTENING_SUMMARIES_PROJECTION +
        " WHERE songKey = :key AND ${ListeningRules.RECORDED_SQL} AND ${ListeningRules.NOT_FUTURE_SQL} GROUP BY songKey")
    fun observeSongActivity(key: String): Flow<SongListeningSummary?>

    @Query(LISTENING_SUMMARIES_SQL)
    fun observeListeningSummaries(): Flow<List<SongListeningSummary>>

    @RawQuery
    fun readListeningSummarySnapshot(query: SupportSQLiteQuery): List<SongListeningSummary>

    @Query("""
        SELECT songKey, startedAtMs, listenedMs, durationMs, behavior_uniqueHeardMs AS uniqueHeardMs,
            behavior_startReason AS startReason, behavior_endReason AS endReason,
            COALESCE(behavior_lastMeaningfulAtMs, startedAtMs) AS listenedAtMs,
            ${ListeningRules.MEANINGFUL_SQL} AS meaningful,
            COALESCE(${ListeningRules.NATURAL_COMPLETION_SQL}, 0) AS naturalEnd
        FROM play_events
        WHERE startedAtMs >= :sinceMs AND ${ListeningRules.RECORDED_SQL}
          AND ${ListeningRules.NOT_FUTURE_SQL}
          AND (${ListeningRules.MEANINGFUL_SQL} OR behavior_endReason = 'MANUAL_SKIP')
    """)
    fun readDiscoverActivity(sinceMs: Long): List<DiscoverListeningEvent>

    @Query("SELECT EXISTS(SELECT 1 FROM play_events WHERE ${ListeningRules.RECORDED_SQL} AND ${ListeningRules.NOT_FUTURE_SQL})")
    fun hasRecordedListening(): Boolean

    @Query("SELECT COUNT(*) FROM play_events")
    fun count(): Int

    @Query(
        """
        SELECT * FROM play_events
        ORDER BY startedAtMs DESC
        LIMIT :limit
        """
    )
    fun recent(limit: Int): List<PlayEvent>

    @Query("""
        SELECT * FROM (
            SELECT * FROM play_events
            WHERE startedAtMs >= :fromMs AND startedAtMs < :beforeMs
              AND ${ListeningRules.RECORDED_SQL} AND ${ListeningRules.RECOMMENDATION_EXPOSURE_SQL}
            ORDER BY startedAtMs DESC, id DESC LIMIT :limit
        )
        WHERE ${ListeningRules.MEANINGFUL_SQL}
        ORDER BY startedAtMs DESC, id DESC
    """)
    fun recentForMixes(fromMs: Long, beforeMs: Long, limit: Int): List<PlayEvent>

    @Query(
        """
        SELECT songKey, MIN(startedAtMs) AS oldestStartedAtMs
        FROM play_events
        WHERE startedAtMs > :cutoffMs AND ${ListeningRules.RECORDED_SQL}
          AND ${ListeningRules.NOT_FUTURE_SQL} AND ${ListeningRules.MEANINGFUL_SQL}
        GROUP BY songKey
        HAVING COUNT(*) >= 2
        ORDER BY COUNT(*) DESC, MAX(startedAtMs) DESC, songKey ASC
        """
    )
    fun observeMostPlayed(cutoffMs: Long): Flow<List<MostPlayedRank>>
}

// Sources are separate rows so network refreshes cannot overwrite user lyrics.
@Entity(tableName = "lyrics_entries", primaryKeys = ["songKey", "source"])
data class LyricsEntry(
    val songKey: String,
    val source: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val payload: String,
    val isSynced: Boolean,
    val legacyUri: String?
)

data class DownloadedLyricsMetadata(
    val songKey: String,
    val title: String,
    val artist: String,
    val isSynced: Boolean,
    val sizeBytes: Long
)

@Entity(tableName = "lyrics_source_choices")
data class LyricsSourceChoice(@PrimaryKey val songKey: String, val source: String)

data class StoredLyricsSource(
    val songKey: String,
    val source: String,
    val payload: String,
    val preferred: String?
)

@Dao
interface LyricsDao {
    @Query("SELECT source FROM lyrics_source_choices WHERE songKey = :songKey")
    fun sourceChoice(songKey: String): String?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun putSourceChoice(choice: LyricsSourceChoice)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    fun insertSourceChoice(choice: LyricsSourceChoice): Long

    @Query("SELECT * FROM lyrics_source_choices ORDER BY songKey ASC")
    fun sourceChoicesForBackup(): List<LyricsSourceChoice>

    @Query("SELECT * FROM lyrics_entries ORDER BY songKey ASC, source ASC")
    fun readAllForBackup(): List<LyricsEntry>

    @Query("SELECT * FROM lyrics_entries WHERE songKey = :songKey")
    fun forSong(songKey: String): List<LyricsEntry>

    @Query("""
        SELECT DISTINCT songKey FROM lyrics_entries
        WHERE legacyUri IS NULL AND source IN ('edited', 'user', 'imported', 'embedded', 'fetched')
    """)
    fun storedSongKeys(): List<String>

    @Query("""
        SELECT e.songKey, e.source, e.payload, c.source AS preferred
        FROM lyrics_entries e LEFT JOIN lyrics_source_choices c ON e.songKey = c.songKey
        WHERE e.songKey IN (:songKeys) AND e.legacyUri IS NULL
          AND e.source IN ('edited', 'user', 'imported', 'embedded', 'fetched')
    """)
    fun storedSources(songKeys: List<String>): List<StoredLyricsSource>

    @Query("SELECT EXISTS(SELECT 1 FROM lyrics_entries WHERE legacyUri IS NOT NULL AND source = 'fetched')")
    fun hasUnresolvedDownloads(): Boolean

    @Query("""
        SELECT songKey, title, artist, isSynced, length(CAST(payload AS BLOB)) AS sizeBytes
        FROM lyrics_entries WHERE source = 'fetched'
    """)
    fun downloadedMetadata(): List<DownloadedLyricsMetadata>

    @Query("SELECT * FROM lyrics_entries WHERE legacyUri IS NOT NULL AND source = 'fetched'")
    fun unresolved(): List<LyricsEntry>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    fun insert(entry: LyricsEntry): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun put(entry: LyricsEntry)

    @Query("DELETE FROM lyrics_entries WHERE songKey = :songKey AND source = 'fetched'")
    fun removeDownloaded(songKey: String)

    @Query("DELETE FROM lyrics_entries WHERE songKey = :songKey AND source = 'draft'")
    fun removeDraft(songKey: String)

    @Query("DELETE FROM lyrics_entries WHERE source = 'fetched'")
    fun clearDownloaded()
}

@Entity(tableName = "lyrics_timing")
data class LyricsTimingEntry(
    @PrimaryKey val songKey: String,
    val offsetMs: Int,
    @Embedded val calibration: LyricsCalibration? = null
)

@Dao
interface LyricsTimingDao {
    @Query("SELECT * FROM lyrics_timing WHERE songKey = :songKey")
    fun find(songKey: String): LyricsTimingEntry?

    @Query("SELECT * FROM lyrics_timing ORDER BY songKey")
    fun readAll(): List<LyricsTimingEntry>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    fun insert(entry: LyricsTimingEntry): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun put(entry: LyricsTimingEntry)
}

@Database(
    entities = [
        MusicCollectionEntry::class,
        LegacyImport::class,
        PlaybackQueueEntry::class,
        PlaybackCheckpoint::class,
        PlayEvent::class,
        FavoriteEntry::class,
        LyricsEntry::class,
        LyricsSourceChoice::class,
        PlaylistEntry::class,
        PlaylistTrack::class,
        LyricsTimingEntry::class,
        SongMemory::class,
        com.rex.rexy.data.metadata.MetadataCorrection::class,
        MusicMetadataEntry::class,
        SongFileIdentity::class,
        ListeningCheckpoint::class,
        ListeningSummaryCache::class,
        ListeningSummaryBoundary::class,
        DirtyListeningSummary::class
    ],
    version = 18,
    exportSchema = true
)
abstract class RexyDatabase : RoomDatabase() {

    abstract fun collections(): MusicCollectionDao

    abstract fun playback(): PlaybackPersistenceDao

    abstract fun playEvents(): PlayEventDao

    internal abstract fun listeningCheckpoints(): ListeningCheckpointDao

    abstract fun favorites(): FavoriteDao

    abstract fun lyrics(): LyricsDao

    // Room invalidates the entire table for a draft save. Keep a transactionally updated
    // counter on the writer connection so filtering those events never reads lyric payloads.
    internal fun searchableLyricsRevision(): Long = runInTransaction(java.util.concurrent.Callable {
        val db = openHelper.writableDatabase
        db.execSQL("CREATE TEMP TABLE IF NOT EXISTS lyrics_revision (id INTEGER PRIMARY KEY, revision INTEGER)")
        db.execSQL("INSERT OR IGNORE INTO lyrics_revision VALUES (1, 0)")
        fun track(event: String, condition: String) {
            db.execSQL("""
                CREATE TEMP TRIGGER IF NOT EXISTS lyrics_revision_$event AFTER $event ON lyrics_entries
                WHEN $condition BEGIN UPDATE lyrics_revision SET revision = revision + 1; END
            """.trimIndent())
        }
        track("INSERT", "NEW.source != 'draft'")
        track("DELETE", "OLD.source != 'draft'")
        track("UPDATE", "OLD.source != 'draft' OR NEW.source != 'draft'")
        db.query("SELECT revision FROM lyrics_revision").use {
            check(it.moveToFirst())
            it.getLong(0)
        }
    })

    abstract fun playlists(): PlaylistDao

    abstract fun lyricsTiming(): LyricsTimingDao

    abstract fun memories(): SongMemoryDao

    abstract fun musicMetadata(): MusicMetadataDao

    abstract fun songFileIdentities(): SongFileIdentityDao

    companion object {
        @Volatile
        private var instance: RexyDatabase? = null

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `playback_queue` (
                        `queueIndex` INTEGER NOT NULL,
                        `mediaId` TEXT NOT NULL,
                        `uri` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `artist` TEXT NOT NULL,
                        PRIMARY KEY(`queueIndex`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `playback_checkpoint` (
                        `id` INTEGER NOT NULL,
                        `currentIndex` INTEGER NOT NULL,
                        `positionMs` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
            }
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `play_events` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `songKey` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `artist` TEXT NOT NULL,
                        `album` TEXT NOT NULL,
                        `durationMs` INTEGER NOT NULL,
                        `startedAtMs` INTEGER NOT NULL,
                        `listenedMs` INTEGER NOT NULL,
                        `completed` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS " +
                        "`index_play_events_songKey` " +
                        "ON `play_events` (`songKey`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS " +
                        "`index_play_events_startedAtMs` " +
                        "ON `play_events` (`startedAtMs`)"
                )
            }
        }

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `favorite_entries` (
                        `songKey` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `artist` TEXT NOT NULL,
                        `album` TEXT NOT NULL,
                        `durationMs` INTEGER NOT NULL,
                        `sortOrder` INTEGER NOT NULL,
                        `legacy` INTEGER NOT NULL,
                        PRIMARY KEY(`songKey`)
                    )
                    """.trimIndent()
                )
            }
        }

        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `lyrics_entries` (
                        `songKey` TEXT NOT NULL,
                        `source` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `artist` TEXT NOT NULL,
                        `album` TEXT NOT NULL,
                        `durationMs` INTEGER NOT NULL,
                        `payload` TEXT NOT NULL,
                        `isSynced` INTEGER NOT NULL,
                        `legacyUri` TEXT,
                        PRIMARY KEY(`songKey`, `source`)
                    )
                    """.trimIndent()
                )
            }
        }

        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS `playlists` (
                        `id` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `createdAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                """.trimIndent())
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS `playlist_tracks` (
                        `playlistId` TEXT NOT NULL,
                        `songKey` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `artist` TEXT NOT NULL,
                        `album` TEXT NOT NULL,
                        `durationMs` INTEGER NOT NULL,
                        `position` INTEGER NOT NULL,
                        PRIMARY KEY(`playlistId`, `songKey`),
                        FOREIGN KEY(`playlistId`) REFERENCES `playlists`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                """.trimIndent())
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_playlist_tracks_playlistId_position` ON `playlist_tracks` (`playlistId`, `position`)")
            }
        }

        private val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS `lyrics_timing` (
                        `songKey` TEXT NOT NULL,
                        `offsetMs` INTEGER NOT NULL,
                        PRIMARY KEY(`songKey`)
                    )
                """.trimIndent())
            }
        }

        private val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS `song_memories` (
                        `id` TEXT NOT NULL, `songKey` TEXT NOT NULL,
                        `title` TEXT NOT NULL, `artist` TEXT NOT NULL, `album` TEXT NOT NULL,
                        `durationMs` INTEGER NOT NULL, `text` TEXT NOT NULL,
                        `createdAtMs` INTEGER NOT NULL, `updatedAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                """.trimIndent())
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_song_memories_songKey_createdAtMs` ON `song_memories` (`songKey`, `createdAtMs`)")
            }
        }

        internal val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE song_memories ADD COLUMN playbackPositionMs INTEGER")
                db.execSQL("ALTER TABLE song_memories ADD COLUMN lyricText TEXT")
            }
        }

        internal val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS music_metadata (
                        songKey TEXT NOT NULL PRIMARY KEY,
                        recordingId TEXT,
                        title TEXT,
                        artist TEXT,
                        artistIds TEXT,
                        album TEXT,
                        releaseGroupId TEXT,
                        releaseId TEXT,
                        releaseYear INTEGER,
                        retryAtMs INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        internal val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE lyrics_timing ADD COLUMN fingerprint TEXT")
                for (column in listOf("firstLineMs", "firstVoiceMs", "lastLineMs", "lastVoiceMs", "offsetAtMarkMs")) {
                    db.execSQL("ALTER TABLE lyrics_timing ADD COLUMN $column INTEGER")
                }
            }
        }

        internal val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS metadata_corrections (
                        originalKey TEXT NOT NULL PRIMARY KEY,
                        correctedTitle TEXT NOT NULL,
                        correctedArtist TEXT NOT NULL,
                        correctedAlbum TEXT,
                        selectedRecording TEXT,
                        selectedArtists TEXT
                    )
                """.trimIndent())
            }
        }

        internal val MIGRATION_12_13 = object : Migration(12, 13) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE playback_queue ADD COLUMN songKey TEXT")
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS song_file_identities (
                        songKey TEXT NOT NULL PRIMARY KEY,
                        path TEXT NOT NULL,
                        tagKey TEXT NOT NULL,
                        audioDigest TEXT NOT NULL,
                        revision TEXT NOT NULL,
                        indexStamp TEXT NOT NULL
                    )
                """.trimIndent())
            }
        }

        internal val MIGRATION_13_14 = object : Migration(13, 14) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE play_events ADD COLUMN sessionId TEXT")
                db.execSQL("CREATE UNIQUE INDEX index_play_events_sessionId ON play_events (sessionId)")
                db.execSQL("""
                    CREATE TABLE listening_checkpoints (
                        sessionId TEXT NOT NULL PRIMARY KEY,
                        songKey TEXT NOT NULL,
                        title TEXT NOT NULL,
                        artist TEXT NOT NULL,
                        album TEXT NOT NULL,
                        durationMs INTEGER NOT NULL,
                        startedAtMs INTEGER NOT NULL,
                        listenedMs INTEGER NOT NULL,
                        completed INTEGER
                    )
                """.trimIndent())
            }
        }

        internal val MIGRATION_14_15 = object : Migration(14, 15) {
            override fun migrate(db: SupportSQLiteDatabase) {
                for (table in listOf("play_events", "listening_checkpoints")) {
                    db.execSQL("ALTER TABLE $table ADD COLUMN behavior_depth TEXT")
                    db.execSQL("ALTER TABLE $table ADD COLUMN behavior_uniqueHeardMs INTEGER")
                    db.execSQL("ALTER TABLE $table ADD COLUMN behavior_lastPositionMs INTEGER")
                    db.execSQL("ALTER TABLE $table ADD COLUMN behavior_startReason TEXT")
                    db.execSQL("ALTER TABLE $table ADD COLUMN behavior_endReason TEXT")
                    db.execSQL("ALTER TABLE $table ADD COLUMN behavior_interruptionCount INTEGER")
                    db.execSQL("ALTER TABLE $table ADD COLUMN behavior_lastMeaningfulAtMs INTEGER")
                }
            }
        }

        internal val MIGRATION_15_16 = object : Migration(15, 16) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("DROP INDEX index_play_events_startedAtMs")
                db.execSQL("CREATE INDEX index_play_events_startedAtMs_id ON play_events (startedAtMs, id)")
                db.execSQL("CREATE INDEX index_play_events_songKey_startedAtMs_sessionId ON play_events (songKey, startedAtMs, sessionId)")
                db.execSQL("CREATE TABLE listening_summary_boundary (id INTEGER NOT NULL PRIMARY KEY, beforeMs INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE dirty_listening_summary (songKey TEXT NOT NULL PRIMARY KEY)")
                db.execSQL("""
                    CREATE TABLE listening_summary_cache (
                        songKey TEXT NOT NULL PRIMARY KEY, recordedSessionCount INTEGER NOT NULL,
                        meaningfulPlayCount INTEGER NOT NULL, totalListenedMs INTEGER NOT NULL,
                        sampleCount INTEGER NOT NULL, partialCount INTEGER NOT NULL, lastExposureAtMs INTEGER NOT NULL,
                        lastMeaningfulListenAtMs INTEGER, lastMeaningfulStartedAtMs INTEGER,
                        lastRecommendationExposureStartedAtMs INTEGER, maxSessionCoverageMs INTEGER,
                        manualSelectionCount INTEGER, manualReplayCount INTEGER, manualSkipCount INTEGER, naturalCompletionCount INTEGER
                    )
                """.trimIndent())
            }
        }

        internal val MIGRATION_16_17 = object : Migration(16, 17) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE lyrics_source_choices (songKey TEXT NOT NULL PRIMARY KEY, source TEXT NOT NULL)")
            }
        }

        internal val MIGRATION_17_18 = object : Migration(17, 18) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE playback_queue ADD COLUMN mediaVolume TEXT")
            }
        }

        fun create(context: Context): RexyDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    RexyDatabase::class.java,
                    "rexy.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12, MIGRATION_12_13, MIGRATION_13_14, MIGRATION_14_15, MIGRATION_15_16, MIGRATION_16_17, MIGRATION_17_18)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
