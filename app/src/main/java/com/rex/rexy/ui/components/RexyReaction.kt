package com.rex.rexy.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.delay
import kotlin.random.Random

internal enum class RexyExpression(
    val gaze: Float,
    val raisedBrow: Float,
    val mouthBend: Float
) {
    SideEye(4f, -5f, 3f)
}

@Composable
internal fun RexyReaction(
    modifier: Modifier = Modifier,
    expression: RexyExpression = RexyExpression.SideEye
) {
    val colors = MaterialTheme.colorScheme
    val entrance = remember { Animatable(0f) }
    val eyelids = remember { Animatable(1f) }
    LaunchedEffect(Unit) {
        entrance.animateTo(1f, tween(320))
        while (true) {
            delay(Random.nextLong(4_500L, 8_500L))
            eyelids.animateTo(0f, tween(75))
            eyelids.animateTo(1f, tween(115))
        }
    }

    Canvas(modifier.graphicsLayer {
        alpha = entrance.value
        translationY = size.height * 0.08f * (1f - entrance.value)
    }) {
        val scale = size.minDimension / 100f
        withTransform({
            translate((size.width - 100f * scale) / 2f, (size.height - 100f * scale) / 2f)
            scale(scale, scale, pivot = Offset.Zero)
        }) {
            val ink = colors.onSurface
            val frame = Offset(8f, 13f)
            val frameSize = Size(84f, 74f)
            val corners = CornerRadius(29f)
            drawRoundRect(colors.surfaceContainerHigh, frame, frameSize, corners)
            drawRoundRect(ink, frame, frameSize, corners, style = Stroke(width = 2.5f))

            val brows = Path().apply {
                moveTo(26f, 38f)
                quadraticTo(33f, 31f + expression.raisedBrow, 43f, 35f)
                moveTo(55f, 36f)
                quadraticTo(64f, 37f, 72f, 37f)
            }
            drawPath(brows, ink, style = Stroke(width = 3f, cap = StrokeCap.Round))

            val openness = eyelids.value
            for (x in listOf(35f, 64f)) {
                val eyeHeight = 1.5f + 11.5f * openness
                drawRoundRect(ink, Offset(x - 10f, 48f - eyeHeight / 2f),
                    Size(20f, eyeHeight), CornerRadius(eyeHeight / 2f))
                if (openness > 0.25f) {
                    drawOval(colors.surfaceContainerHigh,
                        Offset(x + expression.gaze - 2.5f, 48f - 4f * openness),
                        Size(5f, 8f * openness))
                }
            }

            val mouth = Path().apply {
                moveTo(45f, 67f)
                quadraticTo(51f, 67f + expression.mouthBend, 58f, 66f)
            }
            drawPath(mouth, ink, style = Stroke(width = 2.75f, cap = StrokeCap.Round))
        }
    }
}
