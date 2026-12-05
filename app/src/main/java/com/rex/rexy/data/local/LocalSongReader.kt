package com.rex.rexy.data.local

import android.content.ContentUris
import android.content.Context
import android.provider.MediaStore

object LocalSongReader {

    fun read(context: Context): List<LocalSong> {
        val songs = mutableListOf<LocalSong>()

        val collection =
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI

        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.ALBUM_ID
        )

        context.contentResolver.query(
            collection,
            projection,
            "${MediaStore.Audio.Media.IS_MUSIC} != 0",
            null,
            "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC"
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
                            ?.takeIf { it.isNotBlank() && it != "<unknown>" }
                            ?: "Unknown album",
                        albumId = cursor.getLong(albumIdColumn)
                    )
                )
            }
        }

        return songs
    }
}