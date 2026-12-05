package com.rex.rexy.data.local

import android.content.Context
import android.net.Uri
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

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
            albumId = albumId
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
    val artist: String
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

@Database(
    entities = [
        MusicCollectionEntry::class,
        LegacyImport::class,
        PlaybackQueueEntry::class,
        PlaybackCheckpoint::class
    ],
    version = 2,
    exportSchema = true
)
abstract class RexyDatabase : RoomDatabase() {

    abstract fun collections(): MusicCollectionDao

    abstract fun playback(): PlaybackPersistenceDao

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

        fun create(context: Context): RexyDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    RexyDatabase::class.java,
                    "rexy.db"
                )
                    .addMigrations(MIGRATION_1_2)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
