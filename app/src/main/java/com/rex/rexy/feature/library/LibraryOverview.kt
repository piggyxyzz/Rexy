
package com.rex.rexy.feature.library

import androidx.compose.foundation.Canvas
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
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
    val pathData = when (name) {
        "playlist" ->
            "M9 6 H21 M9 12 H21 M9 18 H21 " +
                    "M3 6 H4 M3 12 H4 M3 18 H4"

        "heart" ->
            "M20.8 4.8 C18.5 2.5 15 3 12 6 " +
                    "C9 3 5.5 2.5 3.2 4.8 " +
                    "C0.8 7.2 1.5 10.5 4 13 " +
                    "L12 21 L20 13 C22.5 10.5 23.2 7.2 20.8 4.8 Z"

        "album" ->
            "M22 12 A10 10 0 1 1 2 12 " +
                    "A10 10 0 1 1 22 12 Z " +
                    "M15 12 A3 3 0 1 1 9 12 " +
                    "A3 3 0 1 1 15 12 Z"

        "artist" ->
            "M16 7 A4 4 0 1 1 8 7 " +
                    "A4 4 0 1 1 16 7 Z " +
                    "M5 21 V18 C5 13 19 13 19 18 V21"

        "folder" ->
            "M3 5 H9 L12 8 H21 V20 H3 Z"

        "history" ->
            "M22 12 A10 10 0 1 1 2 12 " +
                    "A10 10 0 1 1 22 12 Z M12 6 V12 L16 14"

        "chevron" ->
            "M9 6 L15 12 L9 18"

        else -> ""
    }

    val path = remember(pathData) {
        PathParser()
            .parsePathString(pathData)
            .toPath()
    }

    Canvas(modifier = modifier) {
        scale(
            scaleX = size.width / 24f,
            scaleY = size.height / 24f,
            pivot = Offset.Zero
        ) {
            drawPath(
                path = path,
                color = tint,
                style = Stroke(
                    width = 1.8f,
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round
                )
            )
        }
    }
}
