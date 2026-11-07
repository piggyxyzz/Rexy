
package com.rex.rexy.ui.player

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.size
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

@Composable
internal fun RexySkipButton(
    isNext: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme

    val interactionSource = remember {
        MutableInteractionSource()
    }

    val pressed by interactionSource.collectIsPressedAsState()

    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.86f else 1f,
        animationSpec = spring(
            stiffness = Spring.StiffnessMedium
        ),
        label = "Rexy skip button press"
    )

    IconButton(
        onClick = onClick,
        enabled = enabled,
        interactionSource = interactionSource,
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .semantics {
                contentDescription =
                    if (isNext) "Next track" else "Previous track"
            }
    ) {
        Canvas(modifier = Modifier.size(24.dp)) {
            val tint = colors.onSurface.copy(
                alpha = if (enabled) 0.90f else 0.25f
            )

            val w = size.width
            val h = size.height

            val triangle = Path().apply {
                if (isNext) {
                    moveTo(w * 0.18f, h * 0.18f)
                    lineTo(w * 0.67f, h * 0.50f)
                    lineTo(w * 0.18f, h * 0.82f)
                } else {
                    moveTo(w * 0.82f, h * 0.18f)
                    lineTo(w * 0.33f, h * 0.50f)
                    lineTo(w * 0.82f, h * 0.82f)
                }
                close()
            }

            drawPath(triangle, tint)

            drawRoundRect(
                color = tint,
                topLeft = Offset(
                    x = if (isNext) w * 0.75f else w * 0.17f,
                    y = h * 0.17f
                ),
                size = Size(
                    width = w * 0.12f,
                    height = h * 0.66f
                ),
                cornerRadius = CornerRadius(1.dp.toPx())
            )
        }
    }
}
