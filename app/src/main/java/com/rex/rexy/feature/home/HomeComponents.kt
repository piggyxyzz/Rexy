package com.rex.rexy.feature.home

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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.ui.res.painterResource
import android.graphics.Bitmap
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import com.rex.rexy.data.local.ArtworkColorRepository
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp

@Composable
fun HomeHeader(
    onOpenSettings: () -> Unit
) {
    val midnightGreeting = rememberMidnightOwlGreeting()

    Column(modifier = Modifier.fillMaxWidth()) {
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

            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.linearGradient(
                            listOf(
                                Color(0xFF999999),
                                Color(0xFF383838)
                            )
                        )
                    )
                    .clickable(onClick = onOpenSettings)
            )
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
fun ContinueListeningCard(
    song: LocalSong?,
    isPlaying: Boolean,
    positionMs: Long,
    durationMs: Long,
    onTogglePlayback: () -> Unit,
    onOpenLibrary: () -> Unit,
    onOpenPlayer: () -> Unit
) {

    val heroInteraction = remember {
        MutableInteractionSource()
    }

    val heroPressed by heroInteraction.collectIsPressedAsState()

    val heroScale by animateFloatAsState(
        targetValue = if (heroPressed) 0.993f else 1f,
        animationSpec = tween(
            durationMillis = if (heroPressed) 110 else 180
        ),
        label = "Hero touch scale"
    )

    val heroHighlight by animateFloatAsState(
        targetValue = if (heroPressed) 0.035f else 0f,
        animationSpec = tween(durationMillis = 150),
        label = "Hero touch highlight"
    )

    val context = LocalContext.current.applicationContext

    val heroVisual by produceState<Pair<Bitmap?, Color?>>(
        initialValue = Pair(null, null),
        key1 = song?.uri
    ) {
        if (song == null) {
            value = Pair(null, null)
        } else {
            value = ArtworkColorRepository.load(
                context,
                song.uri
            )
        }
    }

    val progress = if (song != null && durationMs > 0L) {
        (positionMs.toFloat() / durationMs.toFloat())
            .coerceIn(0f, 1f)
    } else {
        0f
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(176.dp)
            .graphicsLayer {
                scaleX = heroScale
                scaleY = heroScale
            }
            .clip(RoundedCornerShape(24.dp))
            .background(Color(0xFF151515))
            .clickable(
                enabled = song != null,
                interactionSource = heroInteraction,
                indication = null,
                onClick = onOpenPlayer
            )
    ) {
        // Crossfade artwork and its atmosphere together.
        Crossfade(
            targetState = heroVisual,
            modifier = Modifier.fillMaxSize(),
            animationSpec = tween(durationMillis = 600),
            label = "Home hero atmosphere transition"
        ) { (artwork, accent) ->

            val baseColor = Color(0xFF0A0A0A)

            val atmosphere = lerp(
                baseColor,
                accent ?: Color(0xFF353535),
                0.48f
            )

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0f to atmosphere,
                            1f to baseColor
                        )
                    )
            ) {
                // Keep the original artwork recognizable.
                if (artwork != null) {
                    Image(
                        bitmap = artwork.asImageBitmap(),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }

                // Artwork-adaptive shading for readable controls.
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0f to atmosphere.copy(alpha = 0.18f),
                                0.36f to atmosphere.copy(alpha = 0.45f),
                                1f to baseColor.copy(alpha = 0.94f)
                            )
                        )
                )
            }
        }

        if (heroHighlight > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Color.White.copy(alpha = heroHighlight)
                    )
            )
        }

        Column(

            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(
                    start = 16.dp,
                    end = 78.dp,
                    bottom = 26.dp
                ),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                text = "Continue Listening",
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.75f)
            )

            Text(
                text = song?.title ?: "Start listening",
                style = MaterialTheme.typography.titleLarge,
                fontSize = 23.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Text(
                text = song?.artist ?: "Explore your library",
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.75f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        IconButton(
            onClick = {
                if (song != null) {
                    onTogglePlayback()
                } else {
                    onOpenLibrary()
                }
            },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 16.dp, bottom = 23.dp)
                .size(44.dp)
                .background(Color.White, CircleShape)
        ) {
            Icon(
                painter = painterResource(
                    id = if (song != null && isPlaying) {
                        android.R.drawable.ic_media_pause
                    } else {
                        android.R.drawable.ic_media_play
                    }
                ),
                contentDescription = when {
                    song == null -> "Open Library"
                    isPlaying -> "Pause"
                    else -> "Play"
                },
                tint = Color(0xFF161616),
                modifier = Modifier.size(24.dp)
            )
        }

        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(
                    start = 16.dp,
                    end = 16.dp,
                    bottom = 10.dp
                )
                .fillMaxWidth()
                .height(3.dp)
                .clip(CircleShape)
                .background(
                    Color.White.copy(alpha = 0.25f)
                )
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(progress)
                    .fillMaxHeight()
                    .background(Color.White)
            )
        }
    }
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
            .clickable(onClick = onClick)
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
                text = song.title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(Modifier.height(4.dp))

            Text(
                text = song.artist,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}


@Composable
fun HomeCollectionShortcut(
    title: String,
    subtitle: String,
    symbol: String,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null
) {
    val shape = RoundedCornerShape(17.dp)

    Column(
        modifier = modifier
            .height(104.dp)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surface)
            .border(
                width = 1.dp,
                color = MaterialTheme.colorScheme.outline
                    .copy(alpha = 0.65f),
                shape = shape
            )
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(14.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = symbol,
            fontSize = 25.sp,
            lineHeight = 26.sp,
            color = MaterialTheme.colorScheme.onSurface
        )

        Column(
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
