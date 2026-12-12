package com.rex.rexy.feature.library

import android.content.Context
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.ui.player.RexyAnimatedPopup
import com.rex.rexy.ui.player.rememberRexyPopupState

internal enum class LibrarySort(val label: String) {
    Custom("Custom order"),
    Title("Title"),
    Artist("Artist"),
    Album("Album"),
    Name("Name"),
    Duration("Duration"),
    Recent("Most recent"),
    SongCount("Song count")
}

@Composable
internal fun rememberLibrarySort(screen: String, default: LibrarySort): MutableState<LibrarySort> {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("library_sort", Context.MODE_PRIVATE) }
    val state = remember(prefs, screen, default) {
        val stored = prefs.getString(screen, null)
        mutableStateOf(LibrarySort.entries.firstOrNull { it.name == stored } ?: default)
    }
    LaunchedEffect(state) {
        snapshotFlow { state.value }.collect { selected ->
            val edit = prefs.edit()
            if (selected == default) edit.remove(screen) else edit.putString(screen, selected.name)
            edit.apply()
        }
    }
    return state
}

@Composable
internal fun LibrarySortMenu(
    sort: MutableState<LibrarySort>,
    options: List<LibrarySort>,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val popup = rememberRexyPopupState()
    val colors = MaterialTheme.colorScheme
    val tint = rememberUpdatedState(colors.surfaceContainerHigh)
    var openedSort by remember { mutableStateOf(sort.value) }
    val anchorHidden = popup.visible && popup.anchorReady
    Box(modifier.minimumInteractiveComponentSize(), contentAlignment = Alignment.Center) {
        Box {
            Row(
                Modifier.heightIn(min = 32.dp)
                    .animateContentSize()
                    .graphicsLayer { alpha = if (anchorHidden) 0f else 1f }
                    .then(if (anchorHidden) Modifier.semantics { hideFromAccessibility() } else Modifier)
                    .clip(CircleShape)
                    .background(colors.surfaceContainerHigh)
                    .border(1.dp, colors.outline.copy(alpha = 0.26f), CircleShape)
                    .clickable(enabled = enabled && !anchorHidden, role = Role.Button) {
                        openedSort = sort.value
                        popup.open()
                    }
                    .padding(horizontal = 12.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Text(
                    (if (popup.visible) openedSort else sort.value).label,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (enabled) colors.onSurface else colors.onSurface.copy(alpha = 0.38f)
                )
                LibraryGlyph("chevron", colors.onSurfaceVariant, Modifier.size(14.dp).rotate(90f))
            }
            RexyAnimatedPopup(popup, tint) {
                options.forEach { option ->
                    RexyPopupItem(divider = option != options.last(), text = {
                        Text(
                            text = if (sort.value == option) "${option.label}  ✓" else option.label,
                            modifier = Modifier.semantics { selected = sort.value == option }
                        )
                    }) { sort.value = option }
                }
            }
        }
    }
}

internal fun List<LocalSong>.sortedForLibrary(sort: LibrarySort): List<LocalSong> = when (sort) {
    LibrarySort.Title -> sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.displayTitle })
    LibrarySort.Artist -> sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.displayArtist })
    LibrarySort.Album -> sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.displayAlbum })
    LibrarySort.Duration -> sortedBy { it.durationMs }
    else -> this
}
