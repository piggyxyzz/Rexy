package com.rex.rexy.data.local

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.util.LruCache
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.lang.ref.WeakReference

/** Shared artwork and accent lookup for Home and Now Playing. */
internal object ArtworkColorRepository {
    private const val MAX_COLORS = 256

    private data class CachedAccent(
        val artwork: WeakReference<Bitmap>,
        val generationId: Int,
        val color: Color?
    )

    private val colors = LruCache<String, CachedAccent>(MAX_COLORS)

    private val locks = Array(32) { Mutex() }

    suspend fun load(
        context: Context,
        uri: Uri
    ): Pair<Bitmap?, Color?> {
        val key = uri.toString()
        val lock = locks[(key.hashCode() and Int.MAX_VALUE) % locks.size]

        // Load artwork and check the existing accent cache.
        val (artwork, generationId) = lock.withLock {
            val bitmap = LocalArtworkReader.load(
                context.applicationContext,
                uri
            ) ?: return Pair(null, null)

            val generation = bitmap.generationId
            val cached = colors.get(key)

            if (
                cached != null &&
                cached.artwork.get() === bitmap &&
                cached.generationId == generation
            ) {
                return Pair(bitmap, cached.color)
            }

            bitmap to generation
        }

        // Perform CPU-intensive extraction outside the mutex.
        val accent = withContext(Dispatchers.Default) {
            extractAlbumColor(artwork)
        }

        // Recheck the cache before publishing the result.
        return lock.withLock {
            val cached = colors.get(key)

            if (
                cached != null &&
                cached.artwork.get() === artwork &&
                cached.generationId == generationId
            ) {
                return@withLock Pair(artwork, cached.color)
            }

            // Avoid replacing a newer cached artwork's accent.
            if (
                LocalArtworkReader.cached(uri) === artwork &&
                artwork.generationId == generationId
            ) {
                colors.put(
                    key,
                    CachedAccent(
                        WeakReference(artwork),
                        generationId,
                        accent
                    )
                )
            }

            Pair(artwork, accent)
        }
    }
}

/**
 * Samples the artwork and selects a colorful hue.
 * White, black and near-gray pixels are ignored.
 */
private fun extractAlbumColor(bitmap: Bitmap?): Color? {
    if (bitmap == null) return null

    val width = bitmap.width
    val height = bitmap.height

    if (width <= 0 || height <= 0) return null

    // Read bitmap pixels in a single operation.
    val pixels = IntArray(width * height)

    bitmap.getPixels(
        pixels,
        0,
        width,
        0,
        0,
        width,
        height
    )

    val weights = FloatArray(12)
    val red = FloatArray(12)
    val green = FloatArray(12)
    val blue = FloatArray(12)

    val hsv = FloatArray(3)
    val sampleCount = 32

    for (y in 0 until sampleCount) {
        val py = (
                (y + 0.5f) * height / sampleCount
                ).toInt().coerceIn(0, height - 1)

        val rowOffset = py * width

        for (x in 0 until sampleCount) {
            val px = (
                    (x + 0.5f) * width / sampleCount
                    ).toInt().coerceIn(0, width - 1)

            val pixel = pixels[rowOffset + px]

            if (AndroidColor.alpha(pixel) < 128) {
                continue
            }

            AndroidColor.colorToHSV(pixel, hsv)

            val saturation = hsv[1]
            val brightness = hsv[2]

            if (
                saturation < 0.20f ||
                brightness < 0.18f ||
                brightness > 0.995f
            ) {
                continue
            }

            // Group similar hues to avoid muddy averages.
            val group = (hsv[0] / 30f)
                .toInt()
                .coerceIn(0, 11)

            val weight = saturation * saturation *
                    (0.4f + 0.6f * brightness)

            weights[group] += weight
            red[group] += AndroidColor.red(pixel) * weight
            green[group] += AndroidColor.green(pixel) * weight
            blue[group] += AndroidColor.blue(pixel) * weight
        }
    }

    val selected = weights.indices.maxByOrNull {
        weights[it]
    } ?: return null

    if (weights[selected] < 0.5f) {
        return null
    }

    val divisor = weights[selected] * 255f

    return Color(
        red = (red[selected] / divisor).coerceIn(0f, 1f),
        green = (green[selected] / divisor).coerceIn(0f, 1f),
        blue = (blue[selected] / divisor).coerceIn(0f, 1f)
    )
}