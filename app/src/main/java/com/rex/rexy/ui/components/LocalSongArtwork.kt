package com.rex.rexy.ui.components

import android.graphics.Bitmap
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import com.rex.rexy.R
import com.rex.rexy.data.local.LocalArtworkReader
import com.rex.rexy.data.local.LocalSong

@Composable
fun LocalSongArtwork(
    song: LocalSong,
    iconSize: Dp,
    modifier: Modifier = Modifier,
    animateArtwork: Boolean = true
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme

    val artwork by produceState<Bitmap?>(
        initialValue = LocalArtworkReader.cached(song.uri),
        key1 = song.uri
    ) {
        value = LocalArtworkReader.cached(song.uri)

        if (value == null) {
            value = LocalArtworkReader.load(
                context.applicationContext,
                song.uri
            )
        }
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

    if (animateArtwork) {
        Crossfade(
            targetState = artwork,
            modifier = modifier,
            animationSpec = tween(durationMillis = 280),
            label = "Local song artwork"
        ) { bitmap ->
            artworkContent(bitmap)
        }
    } else {
        Box(modifier = modifier) {
            artworkContent(artwork)
        }
    }
}