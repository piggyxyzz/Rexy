package com.rex.rexy.ui.player

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

@Composable
internal fun RexyFavoriteButton(
    isFavorite: Boolean,
    onToggle: () -> Unit,
    enabled: Boolean = true,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val heartScale by animateFloatAsState(
        targetValue = if (isFavorite) 1.08f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "Favorite heart scale"
    )
    val heartColor by animateColorAsState(
        targetValue = if (isFavorite) colors.onSurface else colors.onSurfaceVariant,
        animationSpec = tween(200),
        label = "Favorite heart color"
    )

    IconButton(
        onClick = onToggle,
        enabled = enabled,
        modifier = modifier.semantics {
            contentDescription = if (isFavorite) {
                "Remove from Favorites"
            } else {
                "Add to Favorites"
            }
        }
    ) {
        Canvas(
            modifier = Modifier
                .size(24.dp)
                .graphicsLayer {
                    scaleX = heartScale
                    scaleY = heartScale
                }
        ) {
            val w = size.width
            val h = size.height
            val heart = Path().apply {
                moveTo(w * 0.50f, h * 0.84f)
                cubicTo(w * 0.39f, h * 0.74f, w * 0.14f, h * 0.55f, w * 0.14f, h * 0.35f)
                cubicTo(w * 0.14f, h * 0.18f, w * 0.36f, h * 0.10f, w * 0.50f, h * 0.28f)
                cubicTo(w * 0.64f, h * 0.10f, w * 0.86f, h * 0.18f, w * 0.86f, h * 0.35f)
                cubicTo(w * 0.86f, h * 0.55f, w * 0.61f, h * 0.74f, w * 0.50f, h * 0.84f)
                close()
            }

            drawPath(
                path = heart,
                color = heartColor,
                style = if (isFavorite) Fill else Stroke(
                    width = 1.9.dp.toPx(),
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round
                )
            )
        }
    }
}
