package com.rex.rexy.data.metadata

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.data.local.SongKey
import kotlinx.coroutines.flow.Flow

data class MusicMetadata(
    val recordingId: String,
    val title: String,
    val artist: String,
    val artistIds: List<String>,
    val album: String?,
    val releaseGroupId: String?,
    val releaseId: String?,
    val releaseYear: Int?
)

@Entity(tableName = "music_metadata")
data class MusicMetadataEntry(
    @PrimaryKey val songKey: String,
    val recordingId: String?,
    val title: String?,
    val artist: String?,
    val artistIds: String?,
    val album: String?,
    val releaseGroupId: String?,
    val releaseId: String?,
    val releaseYear: Int?,
    val retryAtMs: Long
) {
    internal fun metadata(): MusicMetadata? {
        val id = recordingId ?: return null
        return MusicMetadata(id, requireNotNull(title), requireNotNull(artist), artistIds.orEmpty()
            .split(',').filter(String::isNotEmpty), album, releaseGroupId, releaseId, releaseYear)
    }

    companion object {
        internal fun matched(key: String, result: MusicMetadata) = with(result) {
            MusicMetadataEntry(key, recordingId, title, artist, artistIds.joinToString(","), album,
                releaseGroupId, releaseId, releaseYear, 0)
        }

        internal fun retry(key: String, at: Long) =
            MusicMetadataEntry(key, null, null, null, null, null, null, null, null, at)
    }
}

data class MusicMetadataStatus(val songKey: String, val recordingId: String?, val retryAtMs: Long)

private val originalKeyPattern = Regex("[0-9a-f]{24}")

@Entity(tableName = "metadata_corrections")
data class MetadataCorrection(
    @PrimaryKey val originalKey: String,
    val correctedTitle: String,
    val correctedArtist: String,
    val correctedAlbum: String?,
    val selectedRecording: String? = null,
    val selectedArtists: String? = null
) {
    init {
        require(originalKey.matches(originalKeyPattern))
        require(listOfNotNull(correctedTitle, correctedArtist, correctedAlbum).all {
            it.isNotBlank() && it.length <= 200 && it.none(Char::isISOControl)
        })
        require((selectedRecording == null && selectedArtists == null) ||
            (selectedRecording != null && MUSICBRAINZ_ID.matches(selectedRecording) &&
                !selectedArtists.isNullOrEmpty() && selectedArtists.length <= 4096 && selectedArtists.split(',').all(MUSICBRAINZ_ID::matches)))
    }
}

@Dao
interface MusicMetadataDao {
    @Query("SELECT * FROM music_metadata WHERE recordingId IS NOT NULL")
    fun observeMatches(): Flow<List<MusicMetadataEntry>>

    @Query("SELECT * FROM metadata_corrections ORDER BY originalKey")
    fun corrections(): List<MetadataCorrection>

    @Query("SELECT * FROM metadata_corrections WHERE originalKey = :key")
    fun correction(key: String): MetadataCorrection?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun putCorrection(value: MetadataCorrection)

    @Query("DELETE FROM music_metadata WHERE songKey = :key")
    fun invalidate(key: String)

    @Query("SELECT * FROM metadata_corrections")
    fun observeCorrections(): Flow<List<MetadataCorrection>>

    @Query("SELECT songKey, recordingId, retryAtMs FROM music_metadata")
    suspend fun statuses(): List<MusicMetadataStatus>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun save(entry: MusicMetadataEntry)
}

internal fun usefulAlbum(value: String): Boolean =
    SongKey.normalize(value) !in setOf("", "music", "audio", "unknown", "unknown album", "<unknown>",
        "downloads", "download", "songs", "my music", "various", "various artists")

internal fun knownTag(value: String, unknown: String): Boolean =
    SongKey.normalize(value) !in setOf("", "<unknown>", "unknown", unknown)

internal data class MetadataQuery(val title: String, val artist: String?, val durationMs: Long, val album: String?) {
    companion object {
        fun from(song: LocalSong): MetadataQuery? {
            val title = song.title.trim()
            val artist = song.artist.trim().takeIf { knownTag(it, "unknown artist") }
            val album = song.album.trim().takeIf(::usefulAlbum)
            if (!knownTag(title, "unknown title") || title.length > 200 ||
                (artist?.length ?: 0) > 200 || song.durationMs !in 5_000..21_600_000 ||
                (artist == null && album == null)
            ) return null
            return MetadataQuery(title, artist, song.durationMs, album?.takeIf { it.length <= 200 })
                .takeIf { it.artist != null || it.album != null }
        }
    }
}
