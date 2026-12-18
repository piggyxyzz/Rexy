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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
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
    val anchorHidden = popup.visible && popup.anchorReady
    Box(modifier.minimumInteractiveComponentSize(), contentAlignment = Alignment.Center) {
        Box {
            Row(
                Modifier.heightIn(min = 32.dp)
                    .animateContentSize()
                    .graphicsLayer { alpha = 1f - popup.sortReveal() }
                    .then(if (anchorHidden) Modifier.semantics { hideFromAccessibility() } else Modifier)
                    .clip(CircleShape)
                    .background(colors.surfaceContainerHigh)
                    .border(1.dp, colors.outline.copy(alpha = 0.26f), CircleShape)
                    .clickable(enabled = enabled && !anchorHidden, role = Role.Button) {
                        popup.open()
                    }
                    .padding(horizontal = 12.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Text(
                    sort.value.label,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (enabled) colors.onSurface else colors.onSurface.copy(alpha = 0.38f)
                )
                LibraryGlyph("chevron", colors.onSurfaceVariant, Modifier.size(14.dp).rotate(90f))
            }
            RexyAnimatedPopup(popup, tint, compact = true, sortAnchor = true) {
                options.forEach { option ->
                    RexyPopupItem(divider = option != options.last(), text = {
                        Text(
                            text = if (sort.value == option) "${option.label}  ✓" else option.label,
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.semantics { selected = sort.value == option }
                        )
                    }) { sort.value = option }
                }
            }
        }
    }
}

private data class SongSortKey(val song: LocalSong, val text: String)

internal fun List<LocalSong>.sortedForLibrary(
    sort: LibrarySort,
    checkActive: () -> Unit = {}
): List<LocalSong> {
    if (size < 2) return this
    if (sort == LibrarySort.Duration) {
        return sortedWith { a, b ->
            checkActive()
            a.durationMs.compareTo(b.durationMs)
        }
    }
    val key: (LocalSong) -> String = when (sort) {
        LibrarySort.Title -> LocalSong::displayTitle
        LibrarySort.Artist -> LocalSong::displayArtist
        LibrarySort.Album -> LocalSong::displayAlbum
        else -> return this
    }
    val keyed = mapTo(ArrayList(size)) {
        checkActive()
        SongSortKey(it, key(it))
    }
    keyed.sortWith { a, b ->
        checkActive()
        String.CASE_INSENSITIVE_ORDER.compare(a.text, b.text)
    }
    return keyed.map {
        checkActive()
        it.song
    }
}

internal data class LibraryOrdering<T, R>(val source: List<T>, val sort: LibrarySort, val value: R) {
    fun isCurrent(source: List<T>, sort: LibrarySort): Boolean = this.sort == sort && this.source == source
}

@Composable
internal fun <T, R> rememberLibraryOrdering(
    source: List<T>,
    sort: LibrarySort,
    calculate: (List<T>, LibrarySort, () -> Unit) -> R
): LibraryOrdering<T, R>? = produceState<LibraryOrdering<T, R>?>(null, source, sort) {
    value = withContext(Dispatchers.Default) {
        LibraryOrdering(source, sort, calculate(source, sort) { ensureActive() })
    }
}.value
