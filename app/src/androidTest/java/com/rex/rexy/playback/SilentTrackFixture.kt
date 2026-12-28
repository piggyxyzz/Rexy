package com.rex.rexy.playback

import android.net.Uri
import android.content.ContentValues
import android.provider.MediaStore
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID

internal fun publishSilence(app: android.content.Context, seconds: Int = 60): Uri {
    val resolver = app.contentResolver
    val uri = requireNotNull(resolver.insert(
        MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
        ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "memory-drop-${UUID.randomUUID()}.wav")
            put(MediaStore.MediaColumns.MIME_TYPE, "audio/wav")
            put(MediaStore.MediaColumns.RELATIVE_PATH, "Music/RexyInstrumentation")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
            put(MediaStore.Audio.Media.IS_MUSIC, 1)
        }
    ))
    try {
        val rate = 8000
        val bytes = rate * 2 * seconds
        requireNotNull(resolver.openOutputStream(uri)).use { output ->
            output.write(ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
                .put("RIFF".toByteArray()).putInt(36 + bytes)
                .put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(1)
                .putInt(rate).putInt(rate * 2).putShort(2).putShort(16)
                .put("data".toByteArray()).putInt(bytes).array())
            output.write(ByteArray(bytes))
        }
        check(resolver.update(uri, ContentValues().apply {
            put(MediaStore.MediaColumns.IS_PENDING, 0)
        }, null, null) == 1)
        return uri
    } catch (failure: Exception) {
        resolver.delete(uri, null, null)
        throw failure
    }
}
