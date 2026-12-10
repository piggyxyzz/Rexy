package com.rex.rexy.data.local

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.UUID

object PlaylistStore {
    fun observe(context: Context) = RexyDatabase.create(context).playlists().observePlaylists()
    fun observeTracks(context: Context, id: String) = RexyDatabase.create(context).playlists().observeTracks(id)

    fun observeCoverTracks(context: Context) = RexyDatabase.create(context).playlists().observeCoverTracks()

    private fun validName(name: String): String = name.trim().also {
        require(it.isNotEmpty() && it.length <= 80) { "Enter a name of 1–80 characters." }
    }

    suspend fun create(context: Context, name: String): String = withContext(Dispatchers.IO) {
        val id = UUID.randomUUID().toString()
        RexyDatabase.create(context).playlists().insertPlaylist(
            PlaylistEntry(id, validName(name), System.currentTimeMillis())
        )
        id
    }

    suspend fun rename(context: Context, id: String, name: String) = withContext(Dispatchers.IO) {
        RexyDatabase.create(context).playlists().rename(id, validName(name))
    }

    suspend fun delete(context: Context, id: String) = withContext(Dispatchers.IO) {
        RexyDatabase.create(context).playlists().delete(id)
    }

    // Only complete library songs should be passed here, never partial player metadata.
    suspend fun add(context: Context, id: String, songs: List<LocalSong>) = withContext(Dispatchers.IO) {
        val db = RexyDatabase.create(context)
        val entries = songs.distinctBy { it.stableKey }
        db.runInTransaction(Runnable {
            val dao = db.playlists()
            check(dao.find(id) != null) { "Playlist no longer exists." }
            val start = dao.highestPosition(id) + 1L
            dao.insertTracks(entries.mapIndexed { index, song ->
                PlaylistTrack(id, song.stableKey, song.title, song.artist,
                    song.album, song.durationMs, start + index)
            })
        })
    }

    suspend fun move(context: Context, id: String, songKey: String, offset: Int) = withContext(Dispatchers.IO) {
        val db = RexyDatabase.create(context)
        db.runInTransaction(Runnable {
            val dao = db.playlists()
            val tracks = dao.readTracks(id).toMutableList()
            val from = tracks.indexOfFirst { it.songKey == songKey }
            val to = from + offset
            if (from !in tracks.indices || to !in tracks.indices || from == to) return@Runnable
            tracks.add(to, tracks.removeAt(from))
            tracks.forEachIndexed { index, track ->
                if (track.position != index.toLong()) dao.updatePosition(id, track.songKey, index.toLong())
            }
        })
    }

    suspend fun remove(context: Context, id: String, songKey: String) = withContext(Dispatchers.IO) {
        RexyDatabase.create(context).playlists().removeTrack(id, songKey)
    }
}
