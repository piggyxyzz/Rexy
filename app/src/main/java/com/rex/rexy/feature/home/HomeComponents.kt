package com.rex.rexy.feature.home

import com.rex.rexy.ui.theme.rexySongRowClick
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import com.rex.rexy.ui.components.RexyFloatingButton
import com.rex.rexy.ui.components.FloatingButtonStyle
import androidx.compose.ui.res.painterResource
import com.rex.rexy.R
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.ui.components.LocalSongArtwork
import androidx.compose.animation.core.tween
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import com.rex.rexy.feature.discover.slotFor
import java.util.Calendar

@Composable
internal fun HomeHeader(
    timeGreeting: String?,
    onOpenSettings: () -> Unit
) {
    val midnightGreeting = rememberMidnightOwlGreeting()

    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = timeGreeting ?: remember { slotFor(Calendar.getInstance().get(Calendar.HOUR_OF_DAY)).greeting },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Rexy",
                style = MaterialTheme.typography.headlineSmall,
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )

            RexyFloatingButton(
                onClick = onOpenSettings,
                style = FloatingButtonStyle.Glass
            ) {
                Icon(
                    painter = painterResource(R.drawable.rexy_profile_outline),
                    contentDescription = "Settings",
                    modifier = Modifier.size(24.dp),
                    tint = MaterialTheme.colorScheme.onSurface
                )
            }
        }

        midnightGreeting?.let { greeting ->
            MidnightOwlMessage(greeting)
        }
    }
}

@Composable
private fun MidnightOwlMessage(greeting: String) {
    val colors = MaterialTheme.colorScheme
    val textColor = lerp(colors.onSurfaceVariant, colors.onSurface, 0.40f)
    val moonColor = lerp(colors.onSurfaceVariant, Color(0xFFB7AEC9), 0.35f)
    val visibility = remember(greeting) { Animatable(0f) }

    LaunchedEffect(greeting) {
        visibility.animateTo(1f, animationSpec = tween(durationMillis = 320))
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .graphicsLayer { alpha = visibility.value },
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Decorative crescent: no font fallback or extra icon dependency.
        Canvas(Modifier.padding(top = 2.dp).size(16.dp)) {
            val w = size.width
            val h = size.height
            val crescent = Path().apply {
                moveTo(w * 0.65f, h * 0.10f)
                cubicTo(w * 0.37f, h * 0.03f, w * 0.11f, h * 0.25f, w * 0.11f, h * 0.53f)
                cubicTo(w * 0.11f, h * 0.82f, w * 0.45f, h * 0.99f, w * 0.79f, h * 0.83f)
                cubicTo(w * 0.48f, h * 0.79f, w * 0.32f, h * 0.54f, w * 0.41f, h * 0.33f)
                cubicTo(w * 0.45f, h * 0.22f, w * 0.54f, h * 0.15f, w * 0.65f, h * 0.10f)
                close()
            }
            drawPath(
                path = crescent,
                color = moonColor,
                style = Stroke(width = 1.35.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        }

        Text(
            text = greeting,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodySmall,
            fontSize = 13.sp,
            lineHeight = 19.sp,
            letterSpacing = 0.sp,
            color = textColor
        )
    }
}

@Composable
fun HomeSectionTitle(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onSurface
    )
}


@Composable
fun HomeArtwork(
    colors: List<Color>,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(
                Brush.linearGradient(colors)
            )
    )
}


@Composable
fun HomeTrackRow(
    title: String,
    artist: String,
    colors: List<Color>
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        HomeArtwork(
            colors = colors,
            modifier = Modifier.size(48.dp)
        )

        Column {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Text(
                text = artist,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun HomeCollectionCard(
    title: String,
    colors: List<Color>,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        HomeArtwork(
            colors = colors,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
        )

        Text(
            text = title,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
@Composable
fun HomeHistoryRow(
    song: LocalSong,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .rexySongRowClick(onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        LocalSongArtwork(
            song = song,
            iconSize = 22.dp,
            modifier = Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(12.dp))
        )

        Column(
            modifier = Modifier.weight(1f)
        ) {
            Text(
                text = song.displayTitle,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(Modifier.height(4.dp))

            Text(
                text = song.displayArtist,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
