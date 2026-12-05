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

    // Limit artwork caching by actual allocated memory,
    // rather than by the number of album covers.
    //
    // Use roughly 1/32 of the app's maximum Java heap,
    // with a minimum of 3 MiB and maximum of 12 MiB.
    private val cacheBudgetBytes = (
            Runtime.getRuntime().maxMemory() / 32L
            ).coerceIn(
            3L * 1024 * 1024,
            12L * 1024 * 1024
        ).toInt()

    private val cache = object :
        LruCache<String, Bitmap>(cacheBudgetBytes) {

        override fun sizeOf(
            key: String,
            value: Bitmap
        ): Int {
            return value.allocationByteCount.coerceAtLeast(1)
        }
    }

    fun cacheSizeBytes(): Long {
        return cache.size().toLong()
    }

    fun cacheLimitBytes(): Long {
        return cache.maxSize().toLong()
    }

    fun cached(uri: Uri): Bitmap? {
        return cache.get(uri.toString())
    }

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