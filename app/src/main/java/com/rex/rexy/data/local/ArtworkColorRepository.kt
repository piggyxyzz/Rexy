package com.rex.rexy.data.local

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.util.LruCache
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** Accent entries survive thumbnail eviction and are shared by every atmosphere. */
internal object ArtworkColorRepository {
    private data class Accent(val color: Color?)
    private val colors = LruCache<LocalArtworkReader.Source, Accent>(1024)
    private val workers = Semaphore(1)
    private val flights = ArtworkFlights<Pair<LocalArtworkReader.Source, Long>, Color?>(
        CoroutineScope(SupervisorJob() + Dispatchers.Default)
    ) { LocalArtworkReader.count(LocalArtworkReader.Diagnostic.SharedRequest) }
    @Volatile private var generation = 0L

    suspend fun load(context: Context, song: LocalSong): Color? {
        val source = LocalArtworkReader.resolve(
            context, LocalArtworkReader.Source(song.uri, song.artworkRevision)
        )
        if (source.revision != null) colors.get(source)?.let { return it.color }
        val epoch = generation
        return flights.load(source to epoch) work@{
            colors.get(source)?.let { return@work it.color }
            val bitmap = LocalArtworkReader.load(context, source, 128) ?: return@work null
            val color = workers.withPermit {
                LocalArtworkReader.count(LocalArtworkReader.Diagnostic.AccentAnalysis)
                extractAlbumColor(bitmap)
            }
            synchronized(colors) {
                if (source.revision != null && epoch == generation) colors.put(source, Accent(color))
            }
            color
        }
    }

    fun clear() = synchronized(colors) {
        generation++
        colors.evictAll()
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