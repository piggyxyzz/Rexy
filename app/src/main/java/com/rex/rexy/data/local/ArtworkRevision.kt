package com.rex.rexy.data.local

import android.content.Context
import android.database.Cursor
import android.os.Build
import android.provider.MediaStore

data class ArtworkRevision(
    val storeVersion: String,
    val modifiedSeconds: Long,
    val sizeBytes: Long,
    val generation: Long
)

internal val artworkRevisionColumns = arrayOf(
    MediaStore.MediaColumns.DATE_MODIFIED,
    MediaStore.MediaColumns.SIZE
) + if (Build.VERSION.SDK_INT >= 30) arrayOf(MediaStore.MediaColumns.GENERATION_MODIFIED) else emptyArray()

internal fun artworkStoreVersion(context: Context): String =
    if (Build.VERSION.SDK_INT >= 29) runCatching { MediaStore.getVersion(context) }.getOrDefault("") else ""

internal fun Cursor.artworkRevision(version: String): ArtworkRevision = ArtworkRevision(
    version,
    getLong(getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_MODIFIED)),
    getLong(getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)),
    if (Build.VERSION.SDK_INT >= 30) {
        getLong(getColumnIndexOrThrow(MediaStore.MediaColumns.GENERATION_MODIFIED))
    } else 0L
)
