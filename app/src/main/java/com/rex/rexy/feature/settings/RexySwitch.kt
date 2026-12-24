package com.rex.rexy.feature.settings

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

private val thumbSpring = spring<Float>(
    dampingRatio = Spring.DampingRatioNoBouncy,
    stiffness = Spring.StiffnessMediumLow
)

@Composable
internal fun RexySwitch(checked: Boolean, interactions: InteractionSource, modifier: Modifier = Modifier) {
    // The toggle row supplies the touch target, keyboard focus and switch semantics.
    val pressed by interactions.collectIsPressedAsState()
    val colors = MaterialTheme.colorScheme
    val position by animateFloatAsState(if (checked) 1f else 0f, thumbSpring, label = "Switch position")
    val radius by animateFloatAsState(if (pressed) 9.5f else 7.5f, thumbSpring, label = "Switch press")
    val track by animateColorAsState(
        if (checked) colors.primary else colors.surfaceContainerHighest, label = "Switch track"
    )
    val thumb by animateColorAsState(
        if (checked) colors.onPrimary else colors.onSurfaceVariant, label = "Switch thumb"
    )
    val outline by animateColorAsState(
        if (checked) colors.primary else colors.onSurfaceVariant, label = "Switch outline"
    )

    Canvas(modifier.size(width = 42.dp, height = 24.dp)) {
        val inset = 0.5.dp.toPx()
        val corner = CornerRadius(size.height / 2f)
        drawRoundRect(track, cornerRadius = corner)
        drawRoundRect(
            outline,
            topLeft = Offset(inset, inset),
            size = Size(size.width - 2 * inset, size.height - 2 * inset),
            cornerRadius = CornerRadius(corner.x - inset),
            style = Stroke(width = 2 * inset)
        )
        val travel = if (layoutDirection == LayoutDirection.Ltr) position else 1f - position
        val anchor = size.height / 2f
        drawCircle(thumb, radius.dp.toPx(), Offset(anchor + (size.width - 2 * anchor) * travel, anchor))
    }
}
