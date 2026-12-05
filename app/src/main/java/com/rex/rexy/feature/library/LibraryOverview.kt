package com.rex.rexy.feature.library

import com.rex.rexy.R
import androidx.compose.ui.res.painterResource
import androidx.compose.material3.Icon
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun LibraryOverview(
    songCount: Int?,
    favoriteCount: Int,
    albumCount: Int?,
    artistCount: Int?,
    localStatus: String,
    onOpen: (String) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(24.dp)

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding(),
        contentPadding = PaddingValues(
            start = 20.dp,
            end = 20.dp,
            top = 12.dp,
            bottom = 210.dp
        )
    ) {
        item {
            Text(
                text = "Library",
                fontSize = 28.sp,
                fontWeight = FontWeight.Bold,
                color = colors.onBackground
            )

            Spacer(Modifier.height(20.dp))
        }

        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(colors.surface)
                    .border(1.dp, colors.outline, shape)
            ) {
                LibraryNavigationRow(
                    title = "Playlists",
                    subtitle = "Coming soon",
                    icon = "playlist"
                )

                LibraryDivider()

                LibraryNavigationRow(
                    title = "Favorites",
                    subtitle = libraryCount(favoriteCount, "song"),
                    icon = "heart",
                    onClick = { onOpen("favorites") }
                )

                LibraryDivider()

                LibraryNavigationRow(
                    title = "Albums",
                    subtitle = albumCount?.let {
                        libraryCount(it, "album")
                    } ?: localStatus,
                    icon = "album",
                    onClick = { onOpen("albums") }
                )

                LibraryDivider()

                LibraryNavigationRow(
                    title = "Artists",
                    subtitle = artistCount?.let {
                        libraryCount(it, "artist")
                    } ?: localStatus,
                    icon = "artist",
                    onClick = { onOpen("artists") }
                )

                LibraryDivider()

                LibraryNavigationRow(
                    title = "Local Files",
                    subtitle = songCount?.let {
                        libraryCount(it, "song")
                    } ?: localStatus,
                    icon = "folder",
                    onClick = { onOpen("local") }
                )

                LibraryDivider()

                LibraryNavigationRow(
                    title = "History",
                    subtitle = "Recently played",
                    icon = "history",
                    onClick = { onOpen("history") }
                )
            }
        }

        item {
            Spacer(Modifier.height(22.dp))

            Text(
                text = "Your Playlists",
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                color = colors.onBackground
            )

            Spacer(Modifier.height(14.dp))

            Text(
                text = "Your playlists will appear here.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun LibraryDivider() {
    HorizontalDivider(
        thickness = 0.5.dp,
        color = MaterialTheme.colorScheme.outline
    )
}

@Composable
private fun LibraryNavigationRow(
    title: String,
    subtitle: String,
    icon: String,
    onClick: (() -> Unit)? = null
) {
    val colors = MaterialTheme.colorScheme

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 60.dp)
            .then(
                if (onClick != null) {
                    Modifier.clickable(onClick = onClick)
                } else {
                    Modifier
                }
            )
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        LibraryGlyph(
            name = icon,
            tint = colors.onSurface
        )

        Spacer(Modifier.width(14.dp))

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                fontSize = 15.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.Medium,
                color = colors.onSurface
            )

            Text(
                text = subtitle,
                fontSize = 13.sp,
                lineHeight = 17.sp,
                color = colors.onSurfaceVariant
            )
        }

        if (onClick != null) {
            LibraryGlyph(
                name = "chevron",
                tint = colors.onSurfaceVariant.copy(alpha = 0.65f),
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

internal fun libraryCount(count: Int, noun: String): String {
    return "$count $noun${if (count == 1) "" else "s"}"
}

@Composable
internal fun LibraryGlyph(
    name: String,
    tint: Color,
    modifier: Modifier = Modifier.size(24.dp)
) {
    val resource = when (name) {
        "playlist" -> R.drawable.rexy_library_playlist
        "heart" -> R.drawable.rexy_library_heart
        "album" -> R.drawable.rexy_library_album
        "artist" -> R.drawable.rexy_library_artist
        "folder" -> R.drawable.rexy_library_folder
        "history" -> R.drawable.rexy_library_history
        "chevron" -> R.drawable.rexy_library_chevron
        else -> null
    }
    if (resource == null) {
        Spacer(modifier = modifier)
    } else {
        Icon(
            painter = painterResource(resource),
            contentDescription = null,
            tint = tint,
            modifier = modifier
        )
    }
}
