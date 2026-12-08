package com.rex.rexy.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.dp

internal data class AtmosphericPalette(
    val top: Color,
    val bottom: Color,
    val light: Color,
    val foreground: Color,
    val actionFill: Color
)

@Composable
internal fun AtmosphericCard(
    palette: AtmosphericPalette,
    modifier: Modifier = Modifier,
    pageOffset: () -> Float = { 0f },
    content: @Composable BoxScope.() -> Unit
) {
    Box(
        modifier.clip(RoundedCornerShape(24.dp)).drawWithCache {
            val base = Brush.verticalGradient(listOf(palette.top, palette.bottom))
            val light = Brush.radialGradient(
                0f to palette.light,
                0.53f to palette.light.copy(alpha = palette.light.alpha * 0.42f),
                1f to palette.light.copy(alpha = 0f),
                center = Offset(size.width * 0.78f, size.height * 0.39f),
                radius = maxOf(size.width * 0.78f, size.height * 0.78f).coerceAtLeast(1f)
            )
            val overscan = size.width * 0.08f
            onDrawBehind {
                drawRect(base)
                // Move only the light. Cache the brushes across drag frames.
                val offset = pageOffset().coerceIn(-1f, 1f) * overscan
                translate(left = offset) {
                    drawRect(
                        light,
                        topLeft = Offset(-overscan, 0f),
                        size = Size(size.width + 2 * overscan, size.height)
                    )
                }
            }
        },
        content = content
    )
}
