package com.rex.rexy.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.rex.rexy.data.lyrics.LyricsSyncDraft
import com.rex.rexy.data.lyrics.lrcTimestamp
import com.rex.rexy.feature.library.PlaylistConfirmSheet
import com.rex.rexy.ui.theme.RexyFontFamily

@Composable
internal fun LyricsSyncEditor(
    initial: LyricsSyncDraft,
    hasSavedDraft: Boolean,
    onCalibrate: (() -> Unit)?,
    panelTint: State<Color>,
    positionMs: Long,
    durationMs: Long,
    isPlaying: Boolean,
    readPosition: () -> Long?,
    onTogglePlayback: () -> Unit,
    onSeek: (Long) -> Unit,
    saving: Boolean,
    onSave: (LyricsSyncDraft) -> Unit,
    onKeep: (LyricsSyncDraft) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val groupShape = RoundedCornerShape(16.dp)
    val groupOutline = colors.onSurface.copy(alpha = 0.14f)
    var draft by remember(initial) { mutableStateOf(initial) }
    var selected by remember(initial) { mutableIntStateOf(initial.times.indexOfFirst { it == null }.coerceAtLeast(0)) }
    var undo by remember(initial) { mutableStateOf<List<Pair<LyricsSyncDraft, Int>>>(emptyList()) }
    var preview by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var confirmClose by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val active = if (preview) draft.times.indexOfLast { it != null && it <= positionMs } else selected
    val changed = draft != initial
    fun change(next: LyricsSyncDraft, nextSelected: Int = selected) {
        if (next != draft) undo = (undo + (draft to selected)).takeLast(50)
        draft = next
        selected = nextSelected
        message = null
    }
    fun mark(time: Long?) {
        if (time == null) { message = "This song is no longer playing."; return }
        try {
            val next = draft.mark(selected, time, durationMs)
            val nextLine = (selected + 1 until next.text.size).firstOrNull { next.times[it] == null }
                ?: next.times.indexOfFirst { it == null }.takeIf { it >= 0 } ?: selected
            change(next, nextLine)
        } catch (e: IllegalArgumentException) { message = e.message }
    }
    fun adjust(delta: Long) {
        val old = draft.times[selected] ?: return
        try { change(draft.mark(selected, (old + delta).coerceAtLeast(0L), durationMs)) }
        catch (e: IllegalArgumentException) { message = e.message }
    }
    fun requestClose() {
        if (!saving) {
            if (changed) confirmClose = true else onDismiss()
        }
    }
    LaunchedEffect(active) {
        if (active >= 0) listState.animateScrollToItem((active - 1).coerceAtLeast(0))
    }
    Dialog(onDismissRequest = { requestClose() }, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)) {
        Surface(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).fillMaxHeight(0.94f),
            shape = RoundedCornerShape(28.dp), color = colors.surface, contentColor = colors.onSurface) {
            Column(Modifier.fillMaxSize().artworkPanelSurface(panelTint, colors.surface).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Synchronize lyrics", fontSize = 21.sp, fontWeight = FontWeight.SemiBold, fontFamily = RexyFontFamily)
                        Text("${draft.count} of ${draft.text.size} lines marked", color = colors.onSurfaceVariant, fontSize = 12.sp)
                    }
                    if (onCalibrate != null && !changed && !preview) {
                        TextButton(onClick = onCalibrate, enabled = !saving) { Text("Calibrate") }
                    }
                    TextButton(onClick = { requestClose() }, enabled = !saving) { Text("Close") }
                }
                LinearProgressIndicator(progress = { draft.count.toFloat() / draft.text.size }, modifier = Modifier.fillMaxWidth(), color = colors.primary, trackColor = colors.surfaceContainerHighest)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (preview) "Preview the timing during playback." else "Tap Mark line when each line starts.", modifier = Modifier.weight(1f), fontSize = 13.sp, color = colors.onSurfaceVariant)
                    TextButton(onClick = {
                        preview = false
                        change(draft.copy(times = List(draft.text.size) { null }), 0)
                        onSeek(0L)
                    }, enabled = draft.count > 0 && !saving) { Text("Start over") }
                }
                LazyColumn(
                    state = listState,
                    modifier = Modifier.weight(1f).fillMaxWidth().clip(groupShape)
                        .border(1.dp, groupOutline, groupShape),
                    contentPadding = PaddingValues(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    itemsIndexed(draft.text, key = { index, _ -> index }) { index, line ->
                        val highlighted = index == active
                        Row(Modifier.fillMaxWidth().background(if (highlighted) colors.surfaceContainerHighest else Color.Transparent, RoundedCornerShape(12.dp))
                            .clickable(enabled = !saving) {
                                selected = index
                                preview = false
                                message = null
                            }.padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(draft.times[index]?.let(::lrcTimestamp) ?: "—:—", fontSize = 12.sp, color = colors.onSurfaceVariant, modifier = Modifier.width(70.dp))
                            Text(line, fontSize = 17.sp, fontFamily = RexyFontFamily, fontWeight = if (highlighted) FontWeight.SemiBold else FontWeight.Normal, color = if (highlighted) colors.onSurface else colors.onSurfaceVariant, modifier = Modifier.weight(1f))
                        }
                    }
                }
                if (message != null) Text(message.orEmpty(), fontSize = 12.sp, color = colors.error)
                Row(
                    Modifier.fillMaxWidth().border(1.dp, groupOutline, groupShape)
                        .padding(horizontal = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(lrcTimestamp(positionMs), fontSize = 14.sp)
                    TextButton(onClick = { onSeek((readPosition()?.minus(5000L) ?: positionMs).coerceAtLeast(0L)) }, enabled = !saving) { Text("−5s") }
                    TextButton(onClick = onTogglePlayback, enabled = !saving) { Text(if (isPlaying) "Pause" else "Play") }
                    TextButton(onClick = { onSeek((readPosition()?.plus(5000L) ?: positionMs).coerceAtMost(durationMs)) }, enabled = !saving) { Text("+5s") }
                }
                if (!preview) {
                    Row(
                        Modifier.fillMaxWidth().border(1.dp, groupOutline, groupShape)
                            .padding(horizontal = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(onClick = { adjust(-100L) }, enabled = !saving && draft.times[selected] != null) { Text("−0.1s") }
                        TextButton(onClick = { draft.times[selected]?.let(onSeek) }, enabled = !saving && draft.times[selected] != null) { Text("Seek line") }
                        TextButton(onClick = { adjust(100L) }, enabled = !saving && draft.times[selected] != null) { Text("+0.1s") }
                    }
                    Button(onClick = { mark(readPosition()) }, enabled = !saving, modifier = Modifier.fillMaxWidth()) { Text(if (draft.times[selected] == null) "Mark line ${selected + 1}" else "Re-mark line ${selected + 1}") }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(onClick = { undo.lastOrNull()?.let { (old, index) -> draft = old; selected = index; undo = undo.dropLast(1); message = null; preview = false } }, enabled = undo.isNotEmpty() && !saving) { Text("Undo") }
                    TextButton(onClick = { preview = !preview; message = null; if (preview) onSeek(0L) }, enabled = draft.count > 0 && !saving) { Text(if (preview) "Edit" else "Preview") }
                    TextButton(onClick = { onKeep(draft) }, enabled = !saving) { Text("Keep draft") }
                }
                Button(onClick = { onSave(draft) }, enabled = draft.complete && !saving, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = colors.surfaceContainerHighest, contentColor = colors.onSurface)) {
                    Text(if (saving) "Saving…" else "Save synchronized lyrics")
                }
            }
        }
    }
    if (confirmClose) {
        var keepDraftOnClose by remember { mutableStateOf<Boolean?>(null) }
        PlaylistConfirmSheet(
            title = "Keep your draft?",
            message = if (hasSavedDraft) {
                "Discard changes returns to your last saved draft. Your existing lyrics won't change."
            } else {
                "Your existing lyrics won't change until you save the completed synchronization."
            },
            action = "Keep draft",
            busy = saving,
            error = null,
            panelTint = panelTint,
            secondaryLabel = "Discard changes",
            destructive = false,
            onDismiss = {
                confirmClose = false
                when (keepDraftOnClose) {
                    true -> onKeep(draft)
                    false -> onDismiss()
                    null -> Unit
                }
            },
            onSecondaryAction = { close ->
                keepDraftOnClose = false
                close()
            }
        ) { close ->
            keepDraftOnClose = true
            close()
        }
    }
}
