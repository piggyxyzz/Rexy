package com.rex.rexy.ui.components

import com.rex.rexy.ui.theme.isLight
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

internal enum class FloatingButtonStyle { Standard, Glass }

@Composable
internal fun RexyFloatingButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: FloatingButtonStyle = FloatingButtonStyle.Standard,
    enabled: Boolean = true,
    content: @Composable () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val highlight by animateFloatAsState(if (pressed) 0.14f else 0.055f, label = "Floating button highlight")
    IconButton(onClick, modifier.size(48.dp), enabled = enabled, interactionSource = interaction) {
        val face = if (style == FloatingButtonStyle.Glass) {
            val foreground = colors.onSurface
            val rimStrength = if (colors.isLight) 0.70f else 1f
            val base = if (colors.isLight) colors.surface.copy(alpha = 0.90f) else Color.Transparent
            Modifier
                .background(base, CircleShape)
                .background(
                    Brush.linearGradient(listOf(
                        foreground.copy(alpha = highlight * if (colors.isLight) 0.08f else 0.72f),
                        foreground.copy(alpha = highlight * if (colors.isLight) 0.42f else 0.20f)
                    )),
                    CircleShape
                )
                .border(
                    width = 1.dp,
                    brush = Brush.linearGradient(
                        0f to foreground.copy(alpha = 0.30f * rimStrength),
                        0.24f to foreground.copy(alpha = 0.13f * rimStrength),
                        0.50f to foreground.copy(alpha = 0.025f * rimStrength),
                        0.76f to foreground.copy(alpha = 0.06f * rimStrength),
                        1f to foreground.copy(alpha = 0.21f * rimStrength)
                    ),
                    shape = CircleShape
                )
        } else {
            Modifier
                .background(
                    Brush.verticalGradient(listOf(
                        lerp(colors.surfaceContainerHigh, colors.onSurface, highlight),
                        colors.surfaceContainerHigh
                    )),
                    CircleShape
                )
                .border(1.dp, colors.outline.copy(alpha = 0.26f), CircleShape)
        }
        Box(
            Modifier.size(38.dp).then(face),
            contentAlignment = Alignment.Center
        ) { content() }
    }
}

/** Page-level Back action with the same surface and hit target as Home's profile shortcut. */
@Composable
internal fun RexyBackButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val tint = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else 0.38f)
    val direction = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 1f else -1f
    RexyFloatingButton(
        onClick = onClick,
        modifier = modifier.semantics { contentDescription = "Back" },
        style = FloatingButtonStyle.Glass,
        enabled = enabled
    ) {
        Canvas(Modifier.size(22.dp)) {
            val tip = center - Offset(7.dp.toPx() * direction, 0f)
            val end = center + Offset(7.dp.toPx() * direction, 0f)
            val diagonal = 6.dp.toPx()
            val stroke = 1.8.dp.toPx()
            drawLine(tint, tip, end, stroke, StrokeCap.Round)
            drawLine(tint, tip, tip + Offset(diagonal * direction, -diagonal), stroke, StrokeCap.Round)
            drawLine(tint, tip, tip + Offset(diagonal * direction, diagonal), stroke, StrokeCap.Round)
        }
    }
}
