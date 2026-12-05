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

    // A null accent is a valid result for monochrome artwork.
    // Weak references do not extend the bitmap cache's memory lifetime.
    private data class CachedAccent(
        val artwork: WeakReference<Bitmap>,
        val generationId: Int,
        val color: Color?
    )

    private val colors = LruCache<String, CachedAccent>(MAX_COLORS)

    // A fixed number of locks avoids retaining one lock per song forever.
    private val locks = Array(32) { Mutex() }

    suspend fun load(
        context: Context,
        uri: Uri
    ): Pair<Bitmap?, Color?> {
        val key = uri.toString()
        val lock = locks[(key.hashCode() and Int.MAX_VALUE) % locks.size]

        return lock.withLock {
            val artwork = LocalArtworkReader.load(context.applicationContext, uri)
                ?: return@withLock Pair(null, null)

            val generationId = artwork.generationId
            val cached = colors.get(key)
            if (cached != null &&
                cached.artwork.get() === artwork &&
                cached.generationId == generationId
            ) {
                return@withLock Pair(artwork, cached.color)
            }

            val accent = withContext(Dispatchers.Default) {
                extractAlbumColor(artwork)
            }

            colors.put(
                key,
                CachedAccent(WeakReference(artwork), generationId, accent)
            )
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
    if (bitmap.width <= 0 || bitmap.height <= 0) return null

    val weights = FloatArray(12)
    val red = FloatArray(12)
    val green = FloatArray(12)
    val blue = FloatArray(12)

    val hsv = FloatArray(3)
    val sampleCount = 32

    for (y in 0 until sampleCount) {
        val py = (
                (y + 0.5f) * bitmap.height / sampleCount
                ).toInt().coerceIn(0, bitmap.height - 1)

        for (x in 0 until sampleCount) {
            val px = (
                    (x + 0.5f) * bitmap.width / sampleCount
                    ).toInt().coerceIn(0, bitmap.width - 1)

            val pixel = bitmap.getPixel(px, py)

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
