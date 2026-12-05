package com.rex.rexy.ui.player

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
import com.rex.rexy.data.local.ArtworkColorRepository
import com.rex.rexy.data.local.LocalSong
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
        accent = ArtworkColorRepository.load(
            context,
            song.uri
        ).second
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
