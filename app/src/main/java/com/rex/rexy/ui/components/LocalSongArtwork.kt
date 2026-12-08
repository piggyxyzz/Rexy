package com.rex.rexy.ui.components

import android.graphics.Bitmap
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import com.rex.rexy.R
import com.rex.rexy.data.local.LocalArtworkReader
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.data.local.artworkTier

@Composable
fun LocalSongArtwork(
    song: LocalSong,
    iconSize: Dp,
    modifier: Modifier = Modifier,
    animateArtwork: Boolean = true,
    requestPixels: Int? = null
) {
    BoxWithConstraints(modifier) {
        val density = LocalDensity.current
        val target = artworkTier(requestPixels ?: with(density) {
            val width = if (constraints.hasBoundedWidth) constraints.maxWidth else 0
            val height = if (constraints.hasBoundedHeight) constraints.maxHeight else 0
            maxOf(width, height).takeIf { it > 0 } ?: (iconSize * 2).roundToPx()
        })
        val source = remember(song.uri, song.artworkRevision) {
            LocalArtworkReader.Source(song.uri, song.artworkRevision)
        }

        if (animateArtwork) {
            Crossfade(
                targetState = source,
                animationSpec = tween(280),
                label = "Local song artwork"
            ) { displayed ->
                SongArtworkContent(displayed, target, iconSize)
            }
        } else {
            SongArtworkContent(source, target, iconSize)
        }
    }
}

@Composable
private fun SongArtworkContent(source: LocalArtworkReader.Source, target: Int, iconSize: Dp) {
    val context = LocalContext.current.applicationContext
    val colors = MaterialTheme.colorScheme
    val epoch by LocalArtworkReader.sourceChanges.collectAsState()
    var artwork by remember(source) {
        mutableStateOf(LocalArtworkReader.cached(source, target))
    }
    LaunchedEffect(context, source, target, epoch) {
        artwork = LocalArtworkReader.cached(source, target)
            ?: LocalArtworkReader.load(context, source, target)
    }

    val artworkContent: @Composable (Bitmap?) -> Unit = { bitmap ->

        val imageBitmap = remember(bitmap) {
            bitmap?.asImageBitmap()
        }

        if (imageBitmap != null) {
            Image(
                bitmap = imageBitmap,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.linearGradient(
                            listOf(
                                colors.surfaceVariant,
                                colors.outline
                            )
                        )
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    painter = painterResource(
                        R.drawable.baseline_library_music_24
                    ),
                    contentDescription = null,
                    tint = colors.onSurface,
                    modifier = Modifier.size(iconSize)
                )
            }
        }
    }

    artworkContent(artwork)
}
