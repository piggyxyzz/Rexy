package com.rex.rexy.ui.theme

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Draw-only compression with a brief confirmation for successful quick taps. */
object RexyIndication : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode =
        RexyPressNode(interactionSource)

    override fun equals(other: Any?): Boolean = other === RexyIndication

    override fun hashCode(): Int = -1
}

internal data class RexyTonalIndication(val tone: Color) : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode =
        RexyPressNode(interactionSource, tone)
}

private class RexyPressNode(
    private val interactionSource: InteractionSource,
    private val tone: Color? = null
) : Modifier.Node(), DrawModifierNode {

    private val pressed = Animatable(0f)
    private val activePresses = mutableSetOf<PressInteraction.Press>()
    private var motion: Job? = null

    override fun onAttach() {
        coroutineScope.launch {
            pressed.snapTo(0f)
            interactionSource.interactions.collect { interaction ->
                when (interaction) {
                    is PressInteraction.Press -> {
                        val first = activePresses.isEmpty()
                        activePresses.add(interaction)
                        if (first) {
                            motion?.cancel()
                            motion = launch {
                                if (tone == null) pressed.animateTo(1f, pressSpec) else pressed.snapTo(1f)
                                delay(CONFIRMATION_MS)
                                if (activePresses.isEmpty()) pressed.animateTo(0f, returnSpec)
                            }
                        }
                    }

                    is PressInteraction.Release -> {
                        if (activePresses.remove(interaction.press) && activePresses.isEmpty() && motion?.isActive != true) {
                            motion = launch { pressed.animateTo(0f, returnSpec) }
                        }
                    }

                    is PressInteraction.Cancel -> {
                        if (activePresses.remove(interaction.press) && activePresses.isEmpty()) {
                            motion?.cancel()
                            motion = launch { pressed.animateTo(0f, cancelSpec) }
                        }
                    }
                }
            }
        }
    }

    override fun onDetach() {
        activePresses.clear()
        motion = null
    }

    override fun ContentDrawScope.draw() {
        val amount = pressed.value
        if (amount == 0f) {
            drawContent()
        } else if (tone != null) {
            drawContent()
            drawRoundRect(tone.copy(alpha = 0.08f * amount), cornerRadius = CornerRadius(8.dp.toPx()))
        } else {
            val shrink = (SINK_DP.dp.toPx() / size.minDimension).coerceIn(MIN_SHRINK, MAX_SHRINK)
            scale(1f - shrink * amount) { this@draw.drawContent() }
        }
    }

    private companion object {
        private const val SINK_DP = 4f
        private const val MIN_SHRINK = 0.015f
        private const val MAX_SHRINK = 0.05f
        private const val CONFIRMATION_MS = 32L
        private val pressSpec = tween<Float>(
            durationMillis = 65,
            easing = CubicBezierEasing(0.2f, 0f, 0.25f, 1f)
        )
        private val returnSpec = spring<Float>(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = 470f,
            visibilityThreshold = 0.015f
        )
        private val cancelSpec = spring<Float>(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = 850f,
            visibilityThreshold = 0.015f
        )
    }
}
