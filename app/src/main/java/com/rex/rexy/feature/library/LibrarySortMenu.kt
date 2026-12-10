package com.rex.rexy.feature.library

import android.content.Context
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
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
    androidx.compose.foundation.layout.Box(modifier) {
        TextButton(onClick = popup::open, enabled = enabled) {
            Text(sort.value.label)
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

internal fun List<LocalSong>.sortedForLibrary(sort: LibrarySort): List<LocalSong> = when (sort) {
    LibrarySort.Title -> sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.title })
    LibrarySort.Artist -> sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.artist })
    LibrarySort.Album -> sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.album })
    LibrarySort.Duration -> sortedBy { it.durationMs }
    else -> this
}
