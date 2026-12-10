package com.rex.rexy.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp

@Composable
internal fun RexyFloatingButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val highlight by animateFloatAsState(if (pressed) 0.14f else 0.055f, label = "Floating button highlight")
    IconButton(onClick, modifier.size(48.dp), interactionSource = interaction) {
        Box(
            Modifier.size(38.dp)
                .background(
                    Brush.verticalGradient(listOf(
                        lerp(colors.surfaceContainerHigh, colors.onSurface, highlight),
                        colors.surfaceContainerHigh
                    )),
                    CircleShape
                )
                .border(1.dp, colors.outline.copy(alpha = 0.26f), CircleShape),
            contentAlignment = Alignment.Center
        ) { content() }
    }
}
