package com.rex.rexy.ui.player

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.rex.rexy.R
import com.rex.rexy.playback.PlaybackUiState

@Composable
fun RexyMiniPlayer(
    state: PlaybackUiState,
    onTogglePlayback: () -> Unit,
    modifier: Modifier = Modifier
) {
    val song = state.song ?: return
    val colors = MaterialTheme.colorScheme

    val progress = if (state.durationMs > 0L) {
        (state.positionMs.toFloat() / state.durationMs)
            .coerceIn(0f, 1f)
    } else {
        0f
    }

    val animatedProgress by animateFloatAsState(
        targetValue = progress,
        animationSpec = tween(
            durationMillis = 300,
            easing = LinearEasing
        ),
        label = "Mini-player progress"
    )

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(30.dp),
        color = colors.surface,
        border = BorderStroke(
            1.dp,
            colors.outline.copy(alpha = 0.7f)
        ),
        shadowElevation = 14.dp
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(62.dp)
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(
                            colors.onSurface.copy(alpha = 0.1f)
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        painter = painterResource(
                            R.drawable.baseline_library_music_24
                        ),
                        contentDescription = null,
                        tint = colors.onSurface,
                        modifier = Modifier.size(23.dp)
                    )
                }

                Crossfade(
                    targetState = song,
                    animationSpec = tween(250),
                    modifier = Modifier.weight(1f),
                    label = "Song information"
                ) { displayedSong ->
                    Column {
                        Text(
                            text = displayedSong.title,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )

                        Text(
                            text = displayedSong.artist,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                val interactionSource = remember {
                    MutableInteractionSource()
                }

                val pressed by interactionSource.collectIsPressedAsState()

                val buttonScale by animateFloatAsState(
                    targetValue = if (pressed) 0.86f else 1f,
                    animationSpec = spring(
                        stiffness = Spring.StiffnessMedium
                    ),
                    label = "Play button press"
                )

                IconButton(
                    onClick = onTogglePlayback,
                    interactionSource = interactionSource,
                    modifier = Modifier.graphicsLayer {
                        scaleX = buttonScale
                        scaleY = buttonScale
                    }
                ) {
                    RexyPlayPauseIcon(state.isPlaying)
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp)
                    .height(2.dp)
                    .clip(RoundedCornerShape(1.dp))
                    .background(
                        colors.onSurface.copy(alpha = 0.15f)
                    )
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(animatedProgress)
                        .fillMaxHeight()
                        .background(colors.onSurface)
                )
            }

            Spacer(Modifier.height(2.dp))
        }
    }
}

@Composable
internal fun RexyPlayPauseIcon(isPlaying: Boolean) {
    val color = MaterialTheme.colorScheme.onSurface

    Crossfade(
        targetState = isPlaying,
        animationSpec = tween(180),
        label = "Play pause icon"
    ) { playing ->
        Canvas(modifier = Modifier.size(24.dp)) {
            if (playing) {
                val barWidth = size.width * 0.17f
                val barHeight = size.height * 0.62f

                listOf(0.25f, 0.58f).forEach { x ->
                    drawRoundRect(
                        color = color,
                        topLeft = Offset(
                            size.width * x,
                            size.height * 0.19f
                        ),
                        size = Size(barWidth, barHeight),
                        cornerRadius = CornerRadius(2.dp.toPx())
                    )
                }
            } else {
                val triangle = Path().apply {
                    moveTo(
                        size.width * 0.30f,
                        size.height * 0.17f
                    )
                    lineTo(
                        size.width * 0.80f,
                        size.height * 0.50f
                    )
                    lineTo(
                        size.width * 0.30f,
                        size.height * 0.83f
                    )
                    close()
                }

                drawPath(triangle, color)
            }
        }
    }
}
