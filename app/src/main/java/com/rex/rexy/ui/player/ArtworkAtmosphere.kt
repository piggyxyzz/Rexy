package com.rex.rexy.ui.player

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import com.rex.rexy.data.local.ArtworkColorRepository
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.data.local.LocalArtworkReader
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import kotlin.math.ceil

@Composable
internal fun rememberArtworkAccent(song: LocalSong): Color? {
    val context = LocalContext.current.applicationContext
    // Keep the previous color while the next cover loads.
    var accent by remember { mutableStateOf<Color?>(null) }

    val sourceEpoch by LocalArtworkReader.sourceChanges.collectAsState()
    LaunchedEffect(song.uri, song.artworkRevision, sourceEpoch) {
        accent = ArtworkColorRepository.load(context, song)
    }
    return accent
}

@Composable
internal fun ArtworkAtmosphere(
    accent: Color?,
    expansion: Float,
    modifier: Modifier = Modifier
) {
    val background = MaterialTheme.colorScheme.background

    val light = background.luminance() >= 0.5f
    // Dark, nearly neutral covers need less pigment against a light canvas.
    val strength = if (light) remember(accent) {
        val color = accent ?: return@remember 0f
        val chroma = maxOf(color.red, color.green, color.blue) - minOf(color.red, color.green, color.blue)
        (0.16f + 0.26f * chroma + 0.12f * color.luminance()).coerceAtMost(0.42f)
    } else 0.48f

    val targetColor = lerp(
        background,
        accent ?: background,
        strength
    )

    // Artwork crossfades within an appearance. The opposite theme's tint can hide the new foreground.
    val animatedColor by key(background) {
        animateColorAsState(
            targetValue = targetColor,
            animationSpec = tween(durationMillis = 900),
            label = "Album atmosphere transition"
        )
    }

    Box(
        modifier = modifier.drawWithCache {
            val middleColor = lerp(background, animatedColor, if (light) 0.35f else 0.68f)
            val gradient = if (light) Brush.verticalGradient(
                0f to lerp(background, animatedColor, 0.65f),
                0.28f to animatedColor,
                0.58f to middleColor,
                0.90f to background
            ) else Brush.verticalGradient(
                0f to animatedColor,
                0.72f to middleColor,
                1f to lerp(background, animatedColor, 0.10f)
            )

            val glowTint = lerp(
                animatedColor,
                Color.White,
                if (light) 0.03f else 0.25f
            )
            val glowAlpha = if (light) 0.22f else 0.26f
            val glowCenter = Offset(size.width * 0.30f, size.height * 0.18f)
            val glowRadius = size.width * 1.05f
            val glow = Brush.radialGradient(
                0f to glowTint.copy(alpha = glowAlpha),
                0.55f to glowTint.copy(alpha = glowAlpha * 0.25f),
                1f to Color.Transparent,
                center = glowCenter,
                radius = glowRadius
            )
            val sheenEnd = 0.32f
            val sheen = Brush.verticalGradient(
                0f to Color.White.copy(alpha = 0.055f),
                sheenEnd to Color.Transparent,
                1f to Color.Transparent,
                endY = size.height
            )
            // Preserve full-size shader coordinates, but skip the transparent rows below the sheen.
            val sheenSize = Size(size.width, ceil(size.height * sheenEnd))

            onDrawBehind {
                val opacity = expansion.coerceIn(0f, 1f)
                if (opacity == 0f) return@onDrawBehind
                drawRect(brush = gradient, alpha = opacity)
                drawRect(brush = glow, alpha = opacity)
                drawRect(brush = sheen, size = sheenSize, alpha = opacity)
            }
        }
    )
}

internal fun artworkPanelTint(surface: Color, mutedText: Color, accent: Color?): Color {
    if (accent == null) return surface
    val textLuminance = mutedText.luminance()

    fun hasContrast(color: Color): Boolean {
        val fillLuminance = color.luminance()
        return (maxOf(fillLuminance, textLuminance) + 0.05f) /
            (minOf(fillLuminance, textLuminance) + 0.05f) >= 4.5f
    }

    fun supported(amount: Float): Boolean {
        val tint = lerp(surface, accent, amount)
        return hasContrast(tint) && hasContrast(panelEdgeColor(tint, surface))
    }

    val preferredAmount = 0.10f
    if (supported(preferredAmount)) return lerp(surface, accent, preferredAmount)

    // Reduce only the palettes that would make secondary text harder to read.
    var lower = 0f
    var upper = preferredAmount
    repeat(6) {
        val amount = (lower + upper) / 2f
        if (supported(amount)) lower = amount else upper = amount
    }
    return lerp(surface, accent, lower)
}

private fun panelEdgeColor(top: Color, surface: Color): Color {
    val edgeLight = if (surface.luminance() < 0.5f) 0.025f else 0.14f
    return lerp(top, Color.White, edgeLight)
}

internal fun artworkPanelGradient(top: Color, surface: Color, height: Float): Brush {
    return Brush.verticalGradient(
        0f to panelEdgeColor(top, surface),
        0.045f to top,
        1f to surface,
        endY = height
    )
}

internal fun Modifier.artworkPanelSurface(tint: State<Color>, surface: Color) = drawWithCache {
    val gradient = artworkPanelGradient(tint.value.copy(alpha = 1f), surface, size.height.coerceAtLeast(1f))
    onDrawBehind { drawRect(gradient) }
}

internal fun DrawScope.drawArtworkPanelFill(
    bounds: Rect,
    radius: Float,
    progress: Float,
    sourceFill: Color,
    surface: Color,
    gradient: Brush
) {
    if (bounds.width <= 0f || bounds.height <= 0f || size.width <= 0f || size.height <= 0f) return

    if (progress < 1f) {
        drawRoundRect(
            color = lerp(sourceFill, surface, progress),
            topLeft = bounds.topLeft,
            size = bounds.size,
            cornerRadius = CornerRadius(radius)
        )
    }
    if (progress == 0f) return

    // Fit the cached gradient to the moving outline. Content uses its normal layout.
    val scaleX = bounds.width / size.width
    val scaleY = bounds.height / size.height
    translate(bounds.left, bounds.top) {
        scale(scaleX, scaleY, pivot = Offset.Zero) {
            drawRoundRect(
                brush = gradient,
                cornerRadius = CornerRadius(radius / scaleX, radius / scaleY),
                alpha = progress
            )
        }
    }
}
