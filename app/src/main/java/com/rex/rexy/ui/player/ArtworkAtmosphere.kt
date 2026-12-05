package com.rex.rexy.ui.player

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import com.rex.rexy.data.local.LocalArtworkReader
import com.rex.rexy.data.local.LocalSong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.geometry.Offset

@Composable
fun ArtworkAtmosphere(
    song: LocalSong,
    expansion: Float,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current.applicationContext
    val background = MaterialTheme.colorScheme.background

    // Keep the previous color while the next cover loads.
    var accent by remember {
        mutableStateOf<Color?>(null)
    }

    LaunchedEffect(song.uri) {
        val artwork = LocalArtworkReader.load(
            context,
            song.uri
        )

        accent = withContext(Dispatchers.Default) {
            extractAlbumColor(artwork)
        }
    }

    // Keep the atmosphere subtle in both themes.
    val strength = if (background.luminance() < 0.5f) {
        0.48f
    } else {
        0.30f
    }

    val targetColor = lerp(
        background,
        accent ?: background,
        strength
    )

    val animatedColor by animateColorAsState(
        targetValue = targetColor,
        animationSpec = tween(durationMillis = 900),
        label = "Album atmosphere transition"
    )

    val middleColor = lerp(
        background,
        animatedColor,
        0.68f
    )

    Box(
        modifier = modifier.drawWithCache {
            // Cache brush/shader objects until the drawing size or palette changes.
            // Expansion only changes their draw alpha.
            val gradient = Brush.verticalGradient(
                0f to animatedColor,
                0.72f to middleColor,
                1f to lerp(background, animatedColor, 0.10f)
            )

            val glowTint = lerp(
                animatedColor,
                Color.White,
                if (background.luminance() < 0.5f) 0.25f else 0.08f
            )
            val glowAlpha = if (background.luminance() < 0.5f) {
                0.26f
            } else {
                0.12f
            }
            val glow = Brush.radialGradient(
                0f to glowTint.copy(alpha = glowAlpha),
                0.55f to glowTint.copy(alpha = glowAlpha * 0.25f),
                1f to Color.Transparent,
                center = Offset(
                    x = size.width * 0.30f,
                    y = size.height * 0.18f
                ),
                radius = size.width * 1.05f
            )
            val sheen = Brush.verticalGradient(
                0f to Color.White.copy(alpha = 0.055f),
                0.32f to Color.Transparent,
                1f to Color.Transparent
            )

            onDrawBehind {
                val opacity = expansion.coerceIn(0f, 1f)
                drawRect(brush = gradient, alpha = opacity)
                drawRect(brush = glow, alpha = opacity)
                drawRect(brush = sheen, alpha = opacity)
            }
        }
    )
}

/**
 * Samples the artwork and selects a colorful hue.
 * White, black and near-gray pixels are ignored.
 */
internal fun extractAlbumColor(bitmap: Bitmap?): Color? {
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