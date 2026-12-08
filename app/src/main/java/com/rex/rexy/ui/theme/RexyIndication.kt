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

    override fun create(interactionSource: InteractionSource): DelegatableNode =
        PressNode(interactionSource)

    override fun equals(other: Any?): Boolean = other === RexyIndication

    override fun hashCode(): Int = -1

    private class PressNode(
        private val interactionSource: InteractionSource
    ) : Modifier.Node(), DrawModifierNode {

        private val pressed = Animatable(0f)
        private var activePress: PressInteraction.Press? = null
        private var motion: Job? = null

        override fun onAttach() {
            coroutineScope.launch {
                pressed.snapTo(0f)
                interactionSource.interactions.collect { interaction ->
                    when (interaction) {
                        is PressInteraction.Press -> {
                            activePress = interaction
                            motion?.cancel()
                            motion = launch {
                                pressed.animateTo(1f, pressSpec)
                                delay(CONFIRMATION_MS)
                                if (activePress == null) pressed.animateTo(0f, returnSpec)
                            }
                        }

                        is PressInteraction.Release -> {
                            if (interaction.press === activePress) {
                                activePress = null
                                // A quick tap can release before the first frame. Let its
                                // compression finish while the click runs independently.
                                if (motion?.isActive != true) {
                                    motion = launch { pressed.animateTo(0f, returnSpec) }
                                }
                            }
                        }

                        is PressInteraction.Cancel -> {
                            if (interaction.press === activePress) {
                                activePress = null
                                motion?.cancel()
                                motion = launch { pressed.animateTo(0f, cancelSpec) }
                            }
                        }
                    }
                }
            }
        }

        override fun onDetach() {
            activePress = null
            motion = null
        }

        override fun ContentDrawScope.draw() {
            val amount = pressed.value
            if (amount == 0f) {
                drawContent()
                return
            }

            val shrink = (SINK_DP.dp.toPx() / size.minDimension)
                .coerceIn(MIN_SHRINK, MAX_SHRINK)

            scale(1f - shrink * amount) {
                this@draw.drawContent()
            }
        }
    }
}
