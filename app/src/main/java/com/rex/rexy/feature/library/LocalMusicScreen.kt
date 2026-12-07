package com.rex.rexy.feature.library

import com.rex.rexy.ui.navigation.LocalRexyBottomClearance
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.data.local.LocalSongReader
import com.rex.rexy.ui.components.LocalSongArtwork
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun LocalMusicScreen(
    onBack: () -> Unit,
    onSongSelected: (LocalSong, List<LocalSong>) -> Unit,
    currentSong: LocalSong? = null
) {
    val context = LocalContext.current

    val permission = if (
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
    ) {
        Manifest.permission.READ_MEDIA_AUDIO
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }

    var permissionGranted by remember {
        mutableStateOf(
            context.checkSelfPermission(permission) ==
                    PackageManager.PERMISSION_GRANTED
        )
    }

    var songs by remember {
        mutableStateOf<List<LocalSong>>(emptyList())
    }

    var isLoading by remember {
        mutableStateOf(permissionGranted)
    }

    var hasError by remember {
        mutableStateOf(false)
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        permissionGranted = granted
    }

    LaunchedEffect(permissionGranted) {
        if (permissionGranted) {
            isLoading = true

            try {
                songs = withContext(Dispatchers.IO) {
                    LocalSongReader.read(context.applicationContext)
                }
                hasError = false
            } catch (e: Exception) {
                hasError = true
            }

            isLoading = false
        }
    }

    // Songs arrive sorted by title, so grouping keeps A to Z order.
    val sections = remember(songs) {
        songs.groupBy { initialOf(it.title) }.toList()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(horizontal = 20.dp)
    ) {
        Spacer(Modifier.height(8.dp))

        TextButton(
            onClick = onBack,
            contentPadding = PaddingValues(0.dp)
        ) {
            Text("← Library")
        }

        Spacer(Modifier.height(8.dp))

        Text(
            text = "Local Files",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )

        Spacer(Modifier.height(8.dp))

        when {
            !permissionGranted -> {
                Text(
                    text = "Allow Rexy to find music stored on your phone.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(Modifier.height(16.dp))

                Button(
                    onClick = { permissionLauncher.launch(permission) }
                ) {
                    Text("Allow music access")
                }
            }

            isLoading -> {
                CircularProgressIndicator()
            }

            hasError -> {
                Text("Unable to read your music library.")
            }

            songs.isEmpty() -> {
                Text(
                    text = "No local music found.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            else -> {
                Text(
                    text = "${songs.size} songs on this device",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall
                )

                Spacer(Modifier.height(16.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ActionPill(
                        text = "Play all",
                        filled = true,
                        onClick = { onSongSelected(songs.first(), songs) }
                    )

                    ActionPill(
                        text = "Shuffle",
                        filled = false,
                        onClick = {
                            val mixed = songs.shuffled()
                            onSongSelected(mixed.first(), mixed)
                        }
                    )
                }

                Spacer(Modifier.height(8.dp))

                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(bottom = LocalRexyBottomClearance.current)
                ) {
                    sections.forEach { (letter, group) ->
                        item(key = "header-$letter") {
                            Text(
                                text = letter,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme
                                    .onSurfaceVariant,
                                modifier = Modifier.padding(
                                    top = 18.dp,
                                    bottom = 4.dp
                                )
                            )
                        }

                        items(group, key = { it.uri.toString() }) { song ->
                            LocalSongRow(
                                song = song,
                                isCurrent = song.uri == currentSong?.uri,
                                onClick = { onSongSelected(song, songs) }
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun initialOf(title: String): String {
    val first = title.trim().firstOrNull()?.uppercaseChar()
        ?: return "#"

    return if (first.isLetter()) first.toString() else "#"
}

@Composable
private fun ActionPill(
    text: String,
    filled: Boolean,
    onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(50)

    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold,
        color = if (filled) colors.background else colors.onSurface,
        modifier = Modifier
            .clip(shape)
            .then(
                if (filled) {
                    Modifier.background(colors.onSurface)
                } else {
                    Modifier.border(
                        width = 1.dp,
                        color = colors.outline,
                        shape = shape
                    )
                }
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 9.dp)
    )
}

@Composable
internal fun LocalSongRow(
    song: LocalSong,
    onClick: () -> Unit,
    isCurrent: Boolean = false
) {
    val colors = MaterialTheme.colorScheme

    val subtitle = if (song.album != "Unknown album") {
        "${song.artist} · ${song.album}"
    } else {
        song.artist
    }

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
                .size(52.dp)
                .clip(RoundedCornerShape(12.dp))
        )

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = song.title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (isCurrent) {
                    FontWeight.Bold
                } else {
                    FontWeight.SemiBold
                },
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (isCurrent) {
            NowPlayingBars(color = colors.onSurface)
        } else {
            Text(
                text = formatDuration(song.durationMs),
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun NowPlayingBars(color: Color) {
    Canvas(Modifier.size(width = 14.dp, height = 14.dp)) {
        val barWidth = size.width / 5f
        val heights = listOf(0.55f, 1f, 0.75f)

        heights.forEachIndexed { index, fraction ->
            val barHeight = size.height * fraction

            drawRoundRect(
                color = color,
                topLeft = Offset(
                    x = index * barWidth * 2f,
                    y = size.height - barHeight
                ),
                size = Size(barWidth, barHeight),
                cornerRadius = CornerRadius(barWidth / 2f)
            )
        }
    }
}

private fun formatDuration(durationMs: Long): String {
    val seconds = durationMs / 1000
    val minutes = seconds / 60
    val remaining = (seconds % 60).toString().padStart(2, '0')

    return "$minutes:$remaining"
}
