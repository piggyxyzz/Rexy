package com.rex.rexy.data.local

import android.content.Context
import android.system.Os
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import com.rex.rexy.data.metadata.audioDigest
import com.rex.rexy.data.metadata.readEmbeddedTags
import java.security.MessageDigest
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow

@Entity(tableName = "song_file_identities")
data class SongFileIdentity(
    @PrimaryKey val songKey: String,
    val path: String,
    val tagKey: String,
    val audioDigest: String,
    val revision: String = "",
    val indexStamp: String = ""
)

@Dao
interface SongFileIdentityDao {
    @Query("SELECT * FROM song_file_identities")
    fun all(): List<SongFileIdentity>

    @Query("SELECT * FROM song_file_identities WHERE path = :path OR songKey IN (:tagKey, :stableKey) OR tagKey = :tagKey")
    fun candidates(path: String?, tagKey: String, stableKey: String = tagKey): List<SongFileIdentity>

    @Query("UPDATE song_file_identities SET indexStamp = :stamp WHERE songKey = :key AND revision = :revision")
    fun markIndexed(key: String, revision: String, stamp: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun put(identity: SongFileIdentity)
}

internal object SongFileIdentities {
    private val refreshRequests = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val libraryChanges = refreshRequests.asSharedFlow()

    fun notifyRestored() { refreshRequests.tryEmit(Unit) }


    private data class VerifiedFile(val path: String, val stamp: String)
    private val verified = object : android.util.LruCache<VerifiedFile, String>(128) {}

    private fun digest(context: Context, song: LocalSong): String? {
        val path = song.mediaPath ?: return null
        val key = song.indexStamp()?.let { VerifiedFile(path, it) }
        key?.let { verified.get(it) }?.let { return it }
        return runCatching { audioDigest(context, song.uri) }.getOrNull()?.also {
            if (key != null) verified.put(key, it)
        }
    }

    fun resolve(context: Context, songs: List<LocalSong>, identities: List<SongFileIdentity>? = null): List<LocalSong> {
        val rows = identities ?: RexyDatabase.create(context).songFileIdentities().all()
        if (rows.isEmpty()) return songs
        val paths = songs.groupingBy { it.mediaPath }.eachCount()
        val bound = rows.filter { it.path.isNotEmpty() && it.path in paths }
        val relocated = portableMatches(context, songs, rows - bound.toSet(), bound)
        val byPath = (bound + relocated).groupBy { it.path }
        val reserved = rows.mapTo(HashSet()) { it.songKey }
        return songs.map { song ->
            val candidates = byPath[song.mediaPath].orEmpty().takeIf { paths[song.mediaPath] == 1 }.orEmpty()
            resolve(context, song, candidates, song.tagKey in reserved)
        }
    }

    fun resolveOne(context: Context, song: LocalSong): LocalSong {
        val rows = RexyDatabase.create(context).songFileIdentities().candidates(song.mediaPath, song.tagKey)
        // MediaStore can still report the original tags immediately after an edit and move.
        val possibleMove = rows.any { row ->
            row.path != song.mediaPath && (row.path.isEmpty() || row.tagKey == song.tagKey ||
                row.audioDigest == digest(context, song))
        }
        if (possibleMove) {
            LocalSongReader.read(context).firstOrNull { it.uri == song.uri }?.let { return it }
        }
        return resolve(context, song, rows.filter { it.path == song.mediaPath }, rows.any { it.songKey == song.tagKey })
    }

    private fun resolve(
        context: Context, song: LocalSong, candidates: List<SongFileIdentity>, reserved: Boolean
    ): LocalSong {
        val match = if (candidates.isEmpty()) null else {
            val stamp = song.indexStamp()
            candidates.singleOrNull { it.indexStamp.isNotEmpty() && it.indexStamp == stamp }
                ?: digest(context, song)?.let { fingerprint ->
                    candidates.singleOrNull { it.audioDigest == fingerprint }
                }
        }
        val key = match?.songKey ?: if (reserved) {
            // A file with the old tags must never inherit the edited file's user data.
            MessageDigest.getInstance("SHA-256")
                .digest("rexy:reserved:${song.tagKey}:${song.mediaPath ?: song.uri}".toByteArray()).lowerHex(12)
        } else return song
        val identified = song.copy(persistentKey = key, tagRevision = match?.revision.orEmpty())
        if (match == null || match.tagKey == song.tagKey) return identified
        val tags = runCatching { readEmbeddedTags(context, song.uri) }.getOrNull() ?: return identified
        return identified.withEmbeddedTags(tags)
    }

    fun portableMatches(
        context: Context, songs: List<LocalSong>, incoming: List<SongFileIdentity>, existing: List<SongFileIdentity>
    ): List<SongFileIdentity> {
        val byTag = songs.groupBy { it.tagKey }
        val occupiedPaths = existing.mapTo(HashSet()) { it.path }
        val occupiedKeys = existing.mapTo(HashSet()) { it.songKey }
        val proposals = incoming.mapNotNull { row ->
            if (row.songKey in occupiedKeys) return@mapNotNull null
            val matches = (byTag[row.tagKey].orEmpty() + byTag[row.songKey].orEmpty()).distinct()
                .filter { it.mediaPath != null && digest(context, it) == row.audioDigest }
            val song = matches.singleOrNull() ?: return@mapNotNull null
            if (song.mediaPath in occupiedPaths ||
                byTag[row.songKey].orEmpty().any { it != song }) return@mapNotNull null
            row.copy(path = requireNotNull(song.mediaPath), tagKey = song.tagKey)
        }
        val counts = proposals.groupingBy { it.path }.eachCount()
        return proposals.filter { counts[it.path] == 1 }
    }
}

internal fun LocalSong.withEmbeddedTags(tags: Map<String, List<String>>): LocalSong {
    val updatedAlbum = tags["ALBUM"]?.firstOrNull() ?: "Unknown album"
    return copy(
        title = tags["TITLE"]?.firstOrNull() ?: title,
        artist = tags["ARTIST"]?.firstOrNull() ?: artist,
        album = updatedAlbum,
        albumId = albumId.takeIf { album == updatedAlbum } ?: 0L
    )
}

internal fun LocalSong.indexStamp(): String? {
    val path = mediaPath ?: return null
    val revision = artworkRevision?.takeIf { it.storeVersion.isNotBlank() && it.generation > 0 } ?: return null
    val stat = runCatching { Os.stat(path) }.getOrNull() ?: return null
    return listOf(revision.storeVersion, revision.generation, id, stat.st_dev, stat.st_ino,
        stat.st_mtime, stat.st_ctime, stat.st_size).joinToString(":")
}
