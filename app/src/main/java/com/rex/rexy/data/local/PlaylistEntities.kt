package com.rex.rexy.data.local

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "playlists")
data class PlaylistEntry(
    @PrimaryKey val id: String,
    val name: String,
    val createdAtMs: Long
)

@Entity(
    tableName = "playlist_tracks",
    primaryKeys = ["playlistId", "songKey"],
    foreignKeys = [ForeignKey(
        entity = PlaylistEntry::class,
        parentColumns = ["id"], childColumns = ["playlistId"],
        onDelete = ForeignKey.CASCADE
    )],
    indices = [Index(value = ["playlistId", "position"])]
)
data class PlaylistTrack(
    val playlistId: String,
    val songKey: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val position: Long
)

data class PlaylistSummary(
    val id: String,
    val name: String,
    val createdAtMs: Long,
    val songCount: Int
)

@Dao
interface PlaylistDao {
    @Query("SELECT * FROM playlists ORDER BY createdAtMs ASC, id ASC")
    fun readAllForBackup(): List<PlaylistEntry>

    @Query("SELECT * FROM playlist_tracks ORDER BY playlistId ASC, position ASC, songKey ASC")
    fun readAllTracksForBackup(): List<PlaylistTrack>

    @Query("SELECT p.id, p.name, p.createdAtMs, COUNT(t.songKey) AS songCount FROM playlists p LEFT JOIN playlist_tracks t ON p.id = t.playlistId GROUP BY p.id ORDER BY p.createdAtMs DESC, p.id ASC")
    fun observePlaylists(): Flow<List<PlaylistSummary>>

    @Query("SELECT playlistId FROM playlist_tracks WHERE songKey = :songKey")
    fun observeContaining(songKey: String): Flow<List<String>>

    @Query("SELECT * FROM playlist_tracks WHERE playlistId = :id ORDER BY position ASC, songKey ASC")
    fun observeTracks(id: String): Flow<List<PlaylistTrack>>

    @Query("""
        SELECT t.* FROM playlists p
        JOIN playlist_tracks t ON t.playlistId = p.id AND t.songKey IN (
            SELECT songKey FROM playlist_tracks WHERE playlistId = p.id
            ORDER BY position, songKey LIMIT 4
        )
        ORDER BY t.playlistId, t.position, t.songKey
    """)
    fun observeCoverTracks(): Flow<List<PlaylistTrack>>

    @Query("SELECT * FROM playlist_tracks WHERE playlistId = :id ORDER BY position, songKey")
    fun readTracks(id: String): List<PlaylistTrack>

    @Query("UPDATE playlist_tracks SET position = :position WHERE playlistId = :id AND songKey = :songKey")
    fun updatePosition(id: String, songKey: String, position: Long)

    @Query("SELECT * FROM playlists WHERE id = :id")
    fun find(id: String): PlaylistEntry?

    @Insert
    fun insertPlaylist(entry: PlaylistEntry)

    @Query("UPDATE playlists SET name = :name WHERE id = :id")
    fun rename(id: String, name: String)

    @Query("DELETE FROM playlists WHERE id = :id")
    fun delete(id: String)

    @Query("SELECT COALESCE(MAX(position), -1) FROM playlist_tracks WHERE playlistId = :id")
    fun highestPosition(id: String): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    fun insertTracks(entries: List<PlaylistTrack>)

    @Query("DELETE FROM playlist_tracks WHERE playlistId = :id AND songKey = :songKey")
    fun removeTrack(id: String, songKey: String)
}
