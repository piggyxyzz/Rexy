package com.rex.rexy.data.local

import android.content.Context
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.util.UUID

@Entity(tableName = "song_memories", indices = [Index(value = ["songKey", "createdAtMs"])])
data class SongMemory(
    @PrimaryKey val id: String,
    val songKey: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val text: String,
    val createdAtMs: Long,
    val updatedAtMs: Long
)

@Dao
interface SongMemoryDao {
    @Query("SELECT * FROM song_memories WHERE songKey = :songKey ORDER BY createdAtMs DESC, id ASC")
    fun observe(songKey: String): Flow<List<SongMemory>>

    @Query("SELECT COUNT(*) FROM song_memories WHERE songKey = :songKey")
    fun observeCount(songKey: String): Flow<Int>

    @Query("SELECT * FROM song_memories ORDER BY createdAtMs ASC, id ASC")
    fun readAll(): List<SongMemory>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    fun insert(memory: SongMemory): Long

    @Query("UPDATE song_memories SET text = :text, updatedAtMs = MAX(createdAtMs, updatedAtMs, :now) WHERE id = :id AND songKey = :songKey")
    fun update(id: String, songKey: String, text: String, now: Long): Int

    @Query("DELETE FROM song_memories WHERE id = :id AND songKey = :songKey")
    fun delete(id: String, songKey: String): Int
}

object SongMemoryStore {
    const val MAX_TEXT = 4000

    // Now Playing can contain partial metadata. Resolve before choosing an identity.
    suspend fun resolve(context: Context, song: LocalSong): LocalSong? = withContext(Dispatchers.IO) {
        LocalSongReader.readById(context, song.id)?.takeIf {
            it.uri == song.uri && SongKey.normalize(it.title) == SongKey.normalize(song.title) &&
                SongKey.normalize(it.artist) == SongKey.normalize(song.artist) &&
                (song.durationMs <= 0 || kotlin.math.abs(it.durationMs - song.durationMs) <= 1000L)
        }
    }

    fun observe(context: Context, key: String) = RexyDatabase.create(context).memories().observe(key)

    fun observeCount(context: Context, key: String) = RexyDatabase.create(context).memories().observeCount(key)

    private fun clean(text: String): String = text.trim().also {
        require(it.isNotBlank() && it.length <= MAX_TEXT) { "Write a memory of 1–4000 characters." }
    }

    suspend fun add(context: Context, song: LocalSong, text: String) = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val entry = SongMemory(UUID.randomUUID().toString(), song.stableKey, song.title,
            song.artist, song.album, song.durationMs, clean(text), now, now)
        check(RexyDatabase.create(context).memories().insert(entry) != -1L) { "Could not save memory." }
    }

    suspend fun edit(context: Context, memory: SongMemory, text: String) = withContext(Dispatchers.IO) {
        check(RexyDatabase.create(context).memories().update(memory.id, memory.songKey,
            clean(text), System.currentTimeMillis()) == 1) { "Memory no longer exists." }
    }

    suspend fun delete(context: Context, memory: SongMemory) = withContext(Dispatchers.IO) {
        check(RexyDatabase.create(context).memories().delete(memory.id, memory.songKey) == 1) { "Memory no longer exists." }
    }
}
