package com.rex.rexy.data.local

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.MediaStore

internal val musicReadPermission: String
    get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Manifest.permission.READ_MEDIA_AUDIO
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }

internal fun Context.hasMusicReadPermission(): Boolean =
    checkSelfPermission(musicReadPermission) == PackageManager.PERMISSION_GRANTED

// The external collection merges all mounted volumes. Generations reset on a store rebuild.
internal fun libraryGeneration(context: Context): Map<String, Pair<String, Long>>? {
    if (android.os.Build.VERSION.SDK_INT < 30) return null
    return runCatching {
        MediaStore.getExternalVolumeNames(context).associateWith { volume ->
            checkNotNull(MediaStore.getVersion(context, volume)) to MediaStore.getGeneration(context, volume)
        }.takeIf { it.isNotEmpty() }
    }.getOrNull()
}

object LocalSongReader {

    private val collection =
        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI

    private val projection = arrayOf(
        MediaStore.Audio.Media._ID,
        MediaStore.Audio.Media.TITLE,
        MediaStore.Audio.Media.ARTIST,
        MediaStore.Audio.Media.DURATION,
        MediaStore.Audio.Media.ALBUM,
        MediaStore.Audio.Media.ALBUM_ID,
        MediaStore.Audio.Media.DATE_ADDED,
        MediaStore.Audio.Media.DATA
    ) + artworkRevisionColumns + if (android.os.Build.VERSION.SDK_INT >= 29) {
        arrayOf(MediaStore.MediaColumns.VOLUME_NAME)
    } else emptyArray()

    fun read(context: Context): List<LocalSong> {
        return SongFileIdentities.resolve(context, readRaw(context))
    }

    internal fun readRaw(context: Context): List<LocalSong> = query(
            context = context,
            selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0",
            selectionArgs = null,
            sortOrder =
                "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC"
        )

    /**
     * One song by MediaStore id, with the same tag cleanup as [read] so a
     * [stableKey] computed here matches the one computed for the library.
     */
    fun readById(context: Context, id: Long): LocalSong? {
        val raw = query(
            context = context,
            selection = "${MediaStore.Audio.Media._ID} = ?",
            selectionArgs = arrayOf(id.toString()),
            sortOrder = null
        ).firstOrNull() ?: return null
        return SongFileIdentities.resolveOne(context, raw)
    }

    private fun query(
        context: Context,
        selection: String,
        selectionArgs: Array<String>?,
        sortOrder: String?
    ): List<LocalSong> {
        val songs = mutableListOf<LocalSong>()
        val artworkVersion = artworkStoreVersion(context)

        context.contentResolver.query(
            collection,
            projection,
            selection,
            selectionArgs,
            sortOrder
        )?.use { cursor ->

            val idColumn = cursor.getColumnIndexOrThrow(
                MediaStore.Audio.Media._ID
            )
            val titleColumn = cursor.getColumnIndexOrThrow(
                MediaStore.Audio.Media.TITLE
            )
            val artistColumn = cursor.getColumnIndexOrThrow(
                MediaStore.Audio.Media.ARTIST
            )
            val durationColumn = cursor.getColumnIndexOrThrow(
                MediaStore.Audio.Media.DURATION
            )
            val albumColumn = cursor.getColumnIndexOrThrow(
                MediaStore.Audio.Media.ALBUM
            )
            val albumIdColumn = cursor.getColumnIndexOrThrow(
                MediaStore.Audio.Media.ALBUM_ID
            )

            val dateAddedColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)

            while (cursor.moveToNext()) {
                val id = cursor.getLong(idColumn)

                val title = cursor.getString(titleColumn)
                    ?.takeIf { it.isNotBlank() }
                    ?: "Unknown title"

                val rawArtist = cursor.getString(artistColumn)

                val artist = rawArtist
                    ?.takeIf {
                        it.isNotBlank() && it != "<unknown>"
                    }
                    ?: "Unknown artist"

                val duration = cursor.getLong(durationColumn)

                val uri = ContentUris.withAppendedId(
                    collection,
                    id
                )

                songs.add(
                    LocalSong(
                        id = id,
                        title = title,
                        artist = artist,
                        durationMs = duration,
                        uri = uri,
                        album = cursor.getString(albumColumn)
                            ?.takeIf {
                                it.isNotBlank() && it != "<unknown>"
                            }
                            ?: "Unknown album",
                        albumId = cursor.getLong(albumIdColumn),
                        artworkRevision = cursor.artworkRevision(artworkVersion),
                        dateAddedSeconds = cursor.getLong(dateAddedColumn),
                        mediaPath = cursor.getString(cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATA)),
                        mediaVolume = cursor.getColumnIndex(MediaStore.MediaColumns.VOLUME_NAME)
                            .takeIf { it >= 0 }?.let(cursor::getString)
                    )
                )
            }
        } ?: error("MediaStore returned no cursor")

        return songs
    }
}
