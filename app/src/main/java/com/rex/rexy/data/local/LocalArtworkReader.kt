package com.rex.rexy.data.local

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object LocalArtworkReader {

    // Keep the eight most recently decoded covers in memory.
    private val cache = LruCache<String, Bitmap>(8)

    suspend fun load(
        context: Context,
        uri: Uri
    ): Bitmap? = withContext(Dispatchers.IO) {

        val key = uri.toString()

        cache.get(key)?.let {
            return@withContext it
        }

        val retriever = MediaMetadataRetriever()

        try {
            retriever.setDataSource(context, uri)

            val bytes = retriever.embeddedPicture
                ?: return@withContext null

            // Read dimensions without allocating the full bitmap.
            val bounds = BitmapFactory.Options().apply {
                inJustDecodeBounds = true
            }

            BitmapFactory.decodeByteArray(
                bytes, 0, bytes.size, bounds
            )

            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                return@withContext null
            }

            // Downsample large artwork to save memory.
            var sampleSize = 1

            while (
                bounds.outWidth / sampleSize > 768 ||
                bounds.outHeight / sampleSize > 768
            ) {
                sampleSize *= 2
            }

            val options = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
            }

            val bitmap = BitmapFactory.decodeByteArray(
                bytes, 0, bytes.size, options
            )

            bitmap?.also {
                cache.put(key, it)
            }

        } catch (_: Exception) {
            null
        } finally {
            retriever.release()
        }
    }
}