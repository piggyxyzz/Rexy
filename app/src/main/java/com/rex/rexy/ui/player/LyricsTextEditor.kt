package com.rex.rexy.ui.player

import com.rex.rexy.ui.theme.rexyEditorColors
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.rex.rexy.data.lyrics.LyricsResult
import com.rex.rexy.data.lyrics.MAX_LYRICS_PAYLOAD_CHARS
import com.rex.rexy.data.lyrics.lrcTimestamp
import com.rex.rexy.feature.library.PlaylistConfirmSheet

@Composable
internal fun LyricsTextEditor(
    base: LyricsResult,
    panelTint: State<Color>,
    saving: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onSave: (List<String>, () -> Unit) -> Unit
) {
    val synced = base as? LyricsResult.Synced
    val original = remember(base) {
        when (base) {
            is LyricsResult.Synced -> base.lines.map { it.text }
            is LyricsResult.Plain -> listOf(base.text)
            else -> emptyList()
        }
    }
    val vocalIndices = remember(original, synced) {
        original.indices.filter { synced == null || original[it].isNotBlank() }
    }
    var edited by remember(base) { mutableStateOf(original) }
    var pendingClose by remember { mutableStateOf<(() -> Unit)?>(null) }
    var discard by remember { mutableStateOf(false) }
    val changed = edited != original
    val valid = edited.isNotEmpty() && vocalIndices.all { edited[it].isNotBlank() } &&
        edited.sumOf { it.length.toLong() } <= MAX_LYRICS_PAYLOAD_CHARS
    val colors = MaterialTheme.colorScheme
    fun requestClose(close: () -> Unit) {
        if (!saving) {
            if (changed) pendingClose = close else close()
        }
    }

    RexyPlayerSheet(
        title = "Edit lyrics",
        panelTint = panelTint,
        onDismiss = onDismiss,
        dismissEnabled = !saving,
        onRequestDismiss = ::requestClose,
        actions = { close ->
            TextButton(onClick = { requestClose(close) }, enabled = !saving) { Text("Cancel") }
            Button(onClick = { onSave(edited, close) }, enabled = changed && valid && !saving) {
                Text(if (saving) "Saving…" else "Save")
            }
        }
    ) { _ ->
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (synced != null) {
                Text("Timing stays unchanged.", color = colors.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall)
            }
            error?.let { Text(it, color = colors.error, style = MaterialTheme.typography.bodySmall) }
            if (!valid) {
                Text("Keep the lyrics non-empty and within the size limit.",
                    color = colors.error, style = MaterialTheme.typography.bodySmall)
            }
            if (synced != null) {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 400.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(vocalIndices, key = { it }) { index ->
                        OutlinedTextField(
                            colors = rexyEditorColors(),
                            value = edited[index],
                            onValueChange = { input ->
                                if ('\n' !in input && '\r' !in input && input.length <= MAX_LYRICS_PAYLOAD_CHARS) {
                                    edited = edited.toMutableList().also { it[index] = input }
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text(lrcTimestamp(synced.lines[index].timeMs)) },
                            shape = RoundedCornerShape(16.dp),
                            enabled = !saving,
                            maxLines = 4
                        )
                    }
                }
            } else if (edited.isNotEmpty()) {
                OutlinedTextField(
                    colors = rexyEditorColors(),
                    value = edited.single(),
                    onValueChange = { if (it.length <= MAX_LYRICS_PAYLOAD_CHARS) edited = listOf(it) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Lyrics") },
                    shape = RoundedCornerShape(16.dp),
                    enabled = !saving,
                    minLines = 3,
                    maxLines = 10
                )
            }
        }
    }

    pendingClose?.let { editorClose ->
        PlaylistConfirmSheet(
            title = "Discard changes?",
            message = "Your saved lyrics will stay unchanged.",
            action = "Discard",
            busy = false,
            error = null,
            panelTint = panelTint,
            onDismiss = {
                pendingClose = null
                if (discard) editorClose()
                discard = false
            }
        ) { close ->
            discard = true
            close()
        }
    }
}
