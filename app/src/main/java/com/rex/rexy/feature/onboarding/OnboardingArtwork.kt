package com.rex.rexy.feature.onboarding

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.rex.rexy.R
import kotlin.coroutines.coroutineContext

private data class FeatureTile(
    val icon: Int,
    val x: Float,
    val y: Float,
    val size: Float,
    val rotation: Float,
    val tint: Color,
    val face: Color
)

private val featureTiles = listOf(
    FeatureTile(R.drawable.baseline_library_music_24, 68f, 56f, 54f, -12f, Color(0xFFC7B1EC), Color(0xFF443951)),
    FeatureTile(R.drawable.rexy_lyrics, 280f, 54f, 49f, 10f, Color(0xFFE0C2D6), Color(0xFF493844)),
    FeatureTile(R.drawable.rexy_favorite_outline, 48f, 190f, 43f, 8f, Color(0xFFE4B4C7), Color(0xFF45353F)),
    FeatureTile(R.drawable.rexy_library_history, 179f, 211f, 48f, -8f, Color(0xFFCEC3E6), Color(0xFF403B51)),
    FeatureTile(R.drawable.baseline_explore_24, 313f, 185f, 51f, 11f, Color(0xFFBED3DF), Color(0xFF35434D))
)

@Composable
internal fun FloatingMusicObjects(preparing: Boolean, modifier: Modifier = Modifier) {
    val preview = LocalInspectionMode.current
    val entrance = remember(preview) { Animatable(if (preview) 1f else 0f) }
    val drift = remember { Animatable(0f) }
    val gathering = animateFloatAsState(
        targetValue = if (preparing) 1f else 0f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 165f),
        label = "Onboarding artwork settles"
    )

    LaunchedEffect(preview) {
        if (!preview) entrance.animateTo(1f, tween(700))
    }
    LaunchedEffect(preparing, preview) {
        if (preview || coroutineContext[MotionDurationScale]?.scaleFactor == 0f) {
            drift.snapTo(0f)
            return@LaunchedEffect
        }
        repeat(2) {
            drift.animateTo(1f, tween(2700))
            drift.animateTo(0f, tween(3200))
        }
    }

    BoxWithConstraints(modifier.clearAndSetSemantics { }, contentAlignment = Alignment.Center) {
        val unit = minOf(maxWidth / 360f, maxHeight / 250f)
        Box(Modifier.size(unit * 360f, unit * 250f)) {
            featureTiles.forEachIndexed { index, tile ->
                val face = remember(tile.face) {
                    Brush.verticalGradient(listOf(tile.face, Color(0xFF22212A)))
                }
                val shape = RoundedCornerShape(unit * 12f)
                Box(
                    modifier = Modifier
                        .absoluteOffset(unit * (tile.x - tile.size / 2f), unit * (tile.y - tile.size / 2f))
                        .size(unit * tile.size)
                        .floatingLayer(
                            entrance = entrance.asState(),
                            drift = drift.asState(),
                            gathering = gathering,
                            onset = 0.12f + index * 0.085f,
                            unit = unit,
                            rotation = tile.rotation,
                            driftDistance = if (index % 2 == 0) -5f else 4f,
                            gatherX = (180f - tile.x) * 0.08f,
                            gatherY = (125f - tile.y) * 0.09f
                        )
                        .drawBehind {
                            drawRoundRect(
                                Color(0xFF17161D),
                                topLeft = Offset(unit.toPx() * 1.5f, unit.toPx() * 4f),
                                size = size,
                                cornerRadius = CornerRadius(unit.toPx() * 12f)
                            )
                        }
                        .background(face, shape)
                        .border(unit, tile.tint.copy(alpha = 0.22f), shape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        painter = painterResource(tile.icon),
                        contentDescription = null,
                        tint = tile.tint,
                        modifier = Modifier.size(unit * 23f)
                    )
                }
            }

            MiniPlayerPreview(
                unit = unit,
                modifier = Modifier
                    .absoluteOffset(unit * 34f, unit * 94f)
                    .size(unit * 292f, unit * 66f)
                    .floatingLayer(
                        entrance = entrance.asState(),
                        drift = drift.asState(),
                        gathering = gathering,
                        onset = 0f,
                        unit = unit,
                        rotation = -3f,
                        driftDistance = -3f,
                        gatherX = 0f,
                        gatherY = -2f
                    )
            )
        }
    }
}

private fun Modifier.floatingLayer(
    entrance: State<Float>,
    drift: State<Float>,
    gathering: State<Float>,
    onset: Float,
    unit: Dp,
    rotation: Float,
    driftDistance: Float,
    gatherX: Float,
    gatherY: Float
): Modifier = graphicsLayer {
    val reveal = FastOutSlowInEasing.transform(((entrance.value - onset) / (1f - onset)).coerceIn(0f, 1f))
    val settled = gathering.value
    alpha = reveal
    scaleX = 0.94f + 0.06f * reveal
    scaleY = scaleX
    rotationZ = rotation * (1f - settled * 0.25f)
    translationX = (unit * gatherX * settled).toPx()
    translationY = (unit * (8f * (1f - reveal) + driftDistance * drift.value + gatherY * settled)).toPx()
}

@Composable
private fun MiniPlayerPreview(unit: Dp, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    val titleSize = with(density) { (unit * 13f).toSp() }
    val subtitleSize = with(density) { (unit * 10f).toSp() }
    val body = remember { Brush.verticalGradient(listOf(Color(0xFF37333F), Color(0xFF25242C))) }
    val shape = RoundedCornerShape(unit * 23f)
    Row(
        modifier = modifier
            .drawBehind {
                drawRoundRect(
                    Color(0xFF16151C),
                    topLeft = Offset(unit.toPx() * 1.5f, unit.toPx() * 5f),
                    size = size,
                    cornerRadius = CornerRadius(unit.toPx() * 23f)
                )
            }
            .background(body, shape)
            .border(unit, Color(0xFF4D4658), shape)
            .padding(horizontal = unit * 12f),
        horizontalArrangement = Arrangement.spacedBy(unit * 11f),
        verticalAlignment = Alignment.CenterVertically
    ) {
        PreviewCover(Modifier.size(unit * 42f))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(unit * 2f)) {
            Text(
                text = "Midnight in Violet",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                fontSize = titleSize,
                lineHeight = titleSize,
                maxLines = 1,
                color = Color(0xFFF3EEF6)
            )
            Text(
                text = "Rexy preview",
                style = MaterialTheme.typography.bodySmall,
                fontSize = subtitleSize,
                lineHeight = subtitleSize,
                maxLines = 1,
                color = Color(0xFFBEB5CA)
            )
        }
        Box(
            modifier = Modifier.size(unit * 37f).drawWithCache {
                val ring = Stroke(width = unit.toPx() * 1.5f, cap = StrokeCap.Round)
                val inset = unit.toPx() * 2f
                val diameter = size.width - 2f * inset
                val play = Path().apply {
                    moveTo(size.width * 0.42f, size.height * 0.32f)
                    lineTo(size.width * 0.68f, size.height * 0.50f)
                    lineTo(size.width * 0.42f, size.height * 0.68f)
                    close()
                }
                onDrawBehind {
                    drawCircle(Color(0xFF544D61), radius = diameter / 2f, style = ring)
                    drawArc(
                        color = Color(0xFFD3B7EF),
                        startAngle = -90f,
                        sweepAngle = 138f,
                        useCenter = false,
                        topLeft = Offset(inset, inset),
                        size = size.copy(width = diameter, height = diameter),
                        style = ring
                    )
                    drawPath(play, Color(0xFFF3EEF6))
                }
            }
        )
    }
}

@Composable
private fun PreviewCover(modifier: Modifier) {
    Spacer(modifier.drawWithCache {
        val sky = Brush.verticalGradient(listOf(Color(0xFF665585), Color(0xFF9B6B90), Color(0xFF382C50)))
        val corner = CornerRadius(size.width * 0.23f)
        val ridge = Path().apply {
            moveTo(size.width * 0.09f, size.height * 0.73f)
            lineTo(size.width * 0.45f, size.height * 0.42f)
            lineTo(size.width * 0.91f, size.height * 0.72f)
            close()
        }
        onDrawBehind {
            drawRoundRect(sky, cornerRadius = corner)
            drawPath(ridge, Color(0xFF514165))
        }
    })
}
