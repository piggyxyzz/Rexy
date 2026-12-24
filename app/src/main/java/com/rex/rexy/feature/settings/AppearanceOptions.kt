package com.rex.rexy.feature.settings

import com.rex.rexy.ui.theme.isLight
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.rex.rexy.data.settings.Appearance
import com.rex.rexy.ui.theme.DarkColorScheme
import com.rex.rexy.ui.theme.LightColorScheme

@Composable
internal fun AppearanceOptions(selected: Appearance, onSelect: (Appearance) -> Unit) {
    SettingsPreviewOptions(Appearance.entries, selected, { it.name }, onSelect) { option ->
        Canvas(Modifier.fillMaxWidth().aspectRatio(1.6f).clip(RoundedCornerShape(8.dp))) {
            when (option) {
                Appearance.System -> {
                    drawInterface(LightColorScheme)
                    clipRect(left = size.width / 2f) { drawInterface(DarkColorScheme) }
                }
                Appearance.Light -> drawInterface(LightColorScheme)
                Appearance.Dark -> drawInterface(DarkColorScheme)
            }
        }
    }
}

@Composable
internal fun <T> SettingsPreviewOptions(
    options: List<T>,
    selected: T?,
    label: (T) -> String,
    onSelect: (T) -> Unit,
    enabled: Boolean = true,
    preview: @Composable (T) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier = Modifier.fillMaxWidth().selectableGroup().padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        for (option in options) {
            val active = option == selected
            val borderWidth by animateDpAsState(
                if (active) 1.25.dp else 1.dp, tween(150), label = "Selection border width"
            )
            val borderColor by animateColorAsState(
                if (active) colors.primary.copy(alpha = 0.84f) else colors.outlineVariant, tween(150), label = "Selection border color"
            )
            val checkAlpha by animateFloatAsState(
                if (active) 1f else 0f, tween(150), label = "Selection check"
            )
            val fill by animateColorAsState(
                if (active && colors.isLight) colors.surfaceContainer else Color.Transparent,
                tween(150), label = "Selection surface"
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(shape)
                    .background(fill)
                    .border(
                        width = borderWidth,
                        color = borderColor,
                        shape = shape
                    )
                    .selectable(active, enabled = enabled, role = Role.RadioButton, onClick = { onSelect(option) })
                    .padding(5.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    preview(option)
                    Canvas(
                        Modifier.align(Alignment.TopEnd).padding(3.dp).size(14.dp)
                            .graphicsLayer { alpha = checkAlpha }
                            .background(colors.primary, CircleShape)
                    ) {
                        val joint = Offset(size.width * 0.43f, size.height * 0.65f)
                        drawLine(colors.onPrimary, Offset(size.width * 0.26f, size.height * 0.49f), joint, 1.5.dp.toPx(), StrokeCap.Round)
                        drawLine(colors.onPrimary, joint, Offset(size.width * 0.74f, size.height * 0.35f), 1.5.dp.toPx(), StrokeCap.Round)
                    }
                }
                Text(label(option), style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

private fun DrawScope.drawInterface(colors: ColorScheme) {
    fun block(color: Color, x: Float, y: Float, width: Float, height: Float, radius: Float = 0.03f) {
        drawRoundRect(
            color,
            Offset(x * size.width, y * size.height),
            Size(width * size.width, height * size.height),
            CornerRadius(radius * size.width)
        )
    }

    drawRect(colors.background)
    block(colors.onSurface, 0.12f, 0.14f, 0.47f, 0.08f)
    block(colors.surfaceContainerHigh, 0.12f, 0.30f, 0.76f, 0.36f, radius = 0.06f)
    block(colors.onSurfaceVariant, 0.18f, 0.37f, 0.18f, 0.22f, radius = 0.04f)
    block(colors.onSurface, 0.43f, 0.40f, 0.33f, 0.05f)
    block(colors.onSurfaceVariant, 0.43f, 0.51f, 0.23f, 0.04f)
    block(colors.surfaceContainerHighest, 0.12f, 0.76f, 0.76f, 0.15f, radius = 0.07f)
    for (index in 0..3) {
        drawCircle(
            colors.onSurfaceVariant,
            radius = size.width * 0.024f,
            center = Offset(size.width * (0.24f + index * 0.17f), size.height * 0.835f)
        )
    }
}
