package com.rex.rexy.feature.library

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.data.local.stableKey
import com.rex.rexy.ui.components.LocalSongArtwork
import com.rex.rexy.ui.components.RexySearchField
import com.rex.rexy.ui.player.RexyPlayerSheet

@Composable
internal fun PlaylistNameSheet(
    title: String,
    initial: String,
    action: String,
    busy: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onSave: (String, () -> Unit) -> Unit
) {
    var name by rememberSaveable { mutableStateOf(initial) }
    val focus = remember { FocusRequester() }
    val keyboard = remember { mutableStateOf<androidx.compose.ui.platform.SoftwareKeyboardController?>(null) }
    val colors = MaterialTheme.colorScheme
    val tint = rememberUpdatedState(colors.surfaceContainerHigh)
    RexyPlayerSheet(
        title, tint, onDismiss, dismissEnabled = !busy,
        onOpened = { focus.requestFocus(); keyboard.value?.show() },
        actions = { close ->
            TextButton(onClick = close, enabled = !busy) { Text("Cancel") }
            Button(onClick = { onSave(name.trim(), close) }, enabled = !busy && name.isNotBlank()) { Text(action) }
        }
    ) { close ->
        val controller = LocalSoftwareKeyboardController.current
        SideEffect { keyboard.value = controller }
        OutlinedTextField(
            value = name,
            onValueChange = { if (it.length <= 80) name = it },
            label = { Text("Playlist name") },
            modifier = Modifier.fillMaxWidth().focusRequester(focus),
            shape = RoundedCornerShape(22.dp),
            singleLine = true,
            readOnly = busy,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = {
                if (!busy && name.isNotBlank()) onSave(name.trim(), close)
            }),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = colors.surfaceContainerHigh,
                unfocusedContainerColor = colors.surfaceContainerHigh
            )
        )
        PlaylistSheetError(error)
    }
}

@Composable
internal fun PlaylistConfirmSheet(
    title: String,
    message: String,
    action: String,
    busy: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    panelTint: State<Color> = rememberUpdatedState(MaterialTheme.colorScheme.surfaceContainerHigh),
    secondaryLabel: String = "Cancel",
    destructive: Boolean = true,
    onSecondaryAction: (close: () -> Unit) -> Unit = { it() },
    onConfirm: (() -> Unit) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    RexyPlayerSheet(
        title, panelTint, onDismiss, dismissEnabled = !busy,
        actions = { close ->
            TextButton(onClick = { onSecondaryAction(close) }, enabled = !busy) { Text(secondaryLabel) }
            Button(
                onClick = { onConfirm(close) }, enabled = !busy,
                colors = if (destructive) {
                    ButtonDefaults.buttonColors(containerColor = colors.error, contentColor = colors.onError)
                } else ButtonDefaults.buttonColors()
            ) { Text(action) }
        }
    ) {
        Text(message, color = colors.onSurfaceVariant)
        PlaylistSheetError(error)
    }
}

@Composable
internal fun PlaylistSongPicker(
    library: List<LocalSong>,
    existing: Set<String>,
    busy: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onAdd: (List<LocalSong>, () -> Unit) -> Unit
) {
    var query by rememberSaveable { mutableStateOf("") }
    var selectedKeys by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    val candidates = remember(library, existing) {
        library.distinctBy { it.stableKey }.filterNot { it.stableKey in existing }
    }
    val visible = remember(candidates, query) {
        val term = query.trim()
        candidates.filter { it.displayTitle.contains(term, true) || it.displayArtist.contains(term, true) }
    }
    val selection = remember(candidates, selectedKeys) {
        val keys = selectedKeys.toHashSet()
        candidates.filter { it.stableKey in keys }
    }
    val colors = MaterialTheme.colorScheme
    RexyPlayerSheet(
        "Add songs", rememberUpdatedState(colors.surfaceContainerHigh), onDismiss, dismissEnabled = !busy,
        actions = { close ->
            TextButton(onClick = close, enabled = !busy) { Text("Cancel") }
            Button(onClick = { onAdd(selection, close) }, enabled = selection.isNotEmpty() && !busy) {
                Text("Add (${selection.size})", Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            }
        }
    ) {
        val keyboard = LocalSoftwareKeyboardController.current
        val focus = LocalFocusManager.current
        RexySearchField(query, { query = it }, "Search songs", onSearch = {
            focus.clearFocus()
            keyboard?.hide()
        })
        PlaylistSheetError(error)
        Spacer(Modifier.height(8.dp))
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 440.dp)) {
            if (visible.isEmpty()) item {
                Text(
                    if (candidates.isEmpty()) "No more songs to add." else "No matching songs.",
                    Modifier.padding(vertical = 16.dp), color = colors.onSurfaceVariant
                )
            }
            items(visible, key = { it.stableKey }) { song ->
                val key = song.stableKey
                val selected = key in selectedKeys
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                        .toggleable(value = selected, enabled = !busy, role = Role.Checkbox) { checked ->
                            selectedKeys = ArrayList(if (checked) selectedKeys + key else selectedKeys - key)
                        }.padding(vertical = 6.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    LocalSongArtwork(song, 22.dp, Modifier.size(46.dp).clip(RoundedCornerShape(10.dp)))
                    Column(Modifier.weight(1f)) {
                        Text(song.displayTitle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(song.displayArtist, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    }
                    Box(
                        Modifier.size(24.dp)
                            .background(if (selected) colors.primary else colors.surface, CircleShape)
                            .border(1.dp, if (selected) colors.primary else colors.outline, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        if (selected) Text("✓", color = colors.onPrimary, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
}

@Composable
private fun PlaylistSheetError(error: String?) {
    if (error != null) Text(error, Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.error)
}
