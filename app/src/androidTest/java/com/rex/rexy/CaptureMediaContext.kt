package com.rex.rexy

import android.content.*
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import com.rex.rexy.data.local.LocalSong
import java.io.File

// SongMemoryStore re-resolves the MediaStore ID. Keep that query and artwork reads
// inside the test process so the personal library never indexes a fixture.
internal class CaptureMediaContext(base: Context, song: LocalSong) : ContextWrapper(base) {
    private val file = File(checkNotNull(song.uri.path))
    val track = song.copy(uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, song.id))
    private val resolver = ContentResolver.wrap(object : ContentProvider() {
        override fun onCreate() = true
        override fun getType(uri: Uri) = "audio/mpeg"
        override fun insert(uri: Uri, values: ContentValues?): Uri = error("Read only")
        override fun update(uri: Uri, values: ContentValues?, where: String?, args: Array<out String>?) = error("Read only")
        override fun delete(uri: Uri, where: String?, args: Array<out String>?) = error("Read only")

        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
            check(uri == track.uri && mode == "r")
            return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        }

        override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
                           args: Array<out String>?, order: String?): MatrixCursor {
            val columns = requireNotNull(projection)
            return MatrixCursor(columns).apply {
                addRow(columns.map {
                    when (it) {
                        MediaStore.Audio.Media._ID -> track.id
                        MediaStore.Audio.Media.TITLE -> track.title
                        MediaStore.Audio.Media.ARTIST -> track.artist
                        MediaStore.Audio.Media.ALBUM -> track.album
                        MediaStore.Audio.Media.ALBUM_ID -> track.albumId
                        MediaStore.Audio.Media.DURATION -> track.durationMs
                        MediaStore.Audio.Media.DATA -> file.path
                        MediaStore.MediaColumns.SIZE -> file.length()
                        else -> 0L
                    }
                })
            }
        }
    })

    override fun getContentResolver(): ContentResolver = resolver
    override fun getApplicationContext(): Context = this
}
