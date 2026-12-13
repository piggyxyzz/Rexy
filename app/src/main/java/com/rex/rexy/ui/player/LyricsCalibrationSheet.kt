package com.rex.rexy.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.rex.rexy.data.lyrics.LyricsCalibration
import com.rex.rexy.data.lyrics.LyricsResult
import com.rex.rexy.data.lyrics.MAX_LYRIC_TIME_MS
import com.rex.rexy.data.lyrics.timedLines
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private enum class CalibrationStep { Beginning, End, Preview, Reset }

@Composable
internal fun LyricsCalibrationSheet(
    source: LyricsResult.Synced,
    saved: LyricsCalibration?,
    offsetMs: Int,
    panelTint: State<Color>,
    position: State<Long>,
    durationMs: Long,
    readPosition: () -> Long?,
    isPlaying: Boolean,
    onTogglePlayback: () -> Unit,
    onSeek: (Long) -> Unit,
    onSave: suspend (LyricsCalibration?) -> Unit,
    onDismiss: (applied: Boolean) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val lines = remember(source) { source.lines.filter { it.text.isNotBlank() } }
    val existing = remember(saved, source, durationMs) { saved?.takeIf { it.matches(source, durationMs) } }
    var step by remember { mutableStateOf(CalibrationStep.Beginning) }
    var selected by remember { mutableIntStateOf(0) }
    var firstIndex by remember { mutableIntStateOf(0) }
    var firstVoice by remember { mutableLongStateOf(0L) }
    var proposed by remember { mutableStateOf<LyricsCalibration?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var applied by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val preview = step == CalibrationStep.Preview || step == CalibrationStep.Reset
    val playbackLines = remember(source, proposed, offsetMs, durationMs, preview) {
        if (preview) source.timedLines(proposed, offsetMs, durationMs).filter { it.text.isNotBlank() }
        else lines
    }
    val active by remember(playbackLines, preview, position) {
        derivedStateOf {
            if (!preview) selected else {
                val now = position.value
                playbackLines.indexOfLast { it.timeMs <= now }
            }
        }
    }
    val list = rememberLazyListState()
    LaunchedEffect(active, step) {
        list.animateScrollToItem((active - 1).coerceAtLeast(0))
    }

    fun startOver() {
        step = CalibrationStep.Beginning
        selected = firstIndex
        proposed = null
        error = null
    }

    fun mark() {
        val now = readPosition()
        if (now == null || now !in 0 until durationMs || now > MAX_LYRIC_TIME_MS ||
            lines[selected].timeMs !in 0..MAX_LYRIC_TIME_MS
        ) {
            error = "Move to the start of the line and try again."
            return
        }
        error = null
        if (step == CalibrationStep.Beginning) {
            firstIndex = selected
            firstVoice = now
            selected = lines.lastIndex
            step = CalibrationStep.End
        } else {
            if (lines[selected].timeMs <= lines[firstIndex].timeMs) {
                error = "Choose a later line for the second mark."
                return
            }
            if (now <= firstVoice) {
                error = "Move past the first mark, then mark the later line."
                return
            }
            proposed = LyricsCalibration(
                source.fingerprint, lines[firstIndex].timeMs, firstVoice,
                lines[selected].timeMs, now, offsetMs
            )
            step = CalibrationStep.Preview
            onSeek((firstVoice - 2000L).coerceAtLeast(0L))
        }
    }

    fun applyChanges(close: () -> Unit) {
        if (saving) return
        saving = true
        scope.launch {
            try {
                onSave(proposed)
                applied = true
                close()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                saving = false
                error = "Couldn’t save timing. Please try again."
            }
        }
    }

    RexyPlayerSheet(
        title = when (step) {
            CalibrationStep.Beginning -> "1 of 2 · Beginning"
            CalibrationStep.End -> "2 of 2 · End"
            CalibrationStep.Preview -> "Preview timing"
            CalibrationStep.Reset -> "Reset calibration?"
        },
        panelTint = panelTint,
        dismissEnabled = !saving,
        onDismiss = { onDismiss(applied) },
        actions = { close ->
            TextButton(enabled = !saving, onClick = close) { Text("Cancel") }
            if (step == CalibrationStep.End || step == CalibrationStep.Preview) {
                TextButton(enabled = !saving, onClick = ::startOver) { Text("Start over") }
            }
            Button(enabled = !saving, onClick = { if (preview) applyChanges(close) else mark() }) {
                Text(when (step) {
                    CalibrationStep.Preview -> "Apply"
                    CalibrationStep.Reset -> "Reset"
                    else -> "Mark now"
                })
            }
        }
    ) {
        Text(
            when (step) {
                CalibrationStep.Beginning -> "Pick a line near the beginning. Tap Mark now as you hear its first word."
                CalibrationStep.End -> "Pick a line near the end. Tap Mark now as you hear its first word."
                CalibrationStep.Preview -> "Listen and check the highlighted words. Tap a line to hear it again."
                CalibrationStep.Reset -> "Listen with the original timing. Your fine adjustment will stay the same."
            },
            style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant
        )
        if (existing != null && step == CalibrationStep.Beginning) {
            TextButton(onClick = { error = null; step = CalibrationStep.Reset }) { Text("Reset calibration") }
        }
        LazyColumn(
            state = list,
            modifier = Modifier.weight(1f, fill = false).heightIn(max = 320.dp).fillMaxWidth(),
            contentPadding = PaddingValues(vertical = 8.dp)
        ) {
            itemsIndexed(playbackLines, key = { index, _ -> index }) { index, line ->
                val enabled = !saving && when (step) {
                    CalibrationStep.Beginning -> line.timeMs < lines.last().timeMs
                    CalibrationStep.End -> line.timeMs > lines[firstIndex].timeMs
                    else -> true
                }
                val highlighted = index == active
                Box(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .background(if (highlighted) colors.surfaceContainerHighest else Color.Transparent, RoundedCornerShape(12.dp))
                        .selectable(selected = highlighted, enabled = enabled) {
                            error = null
                            if (preview) onSeek(line.timeMs) else selected = index
                        }.padding(12.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    Text(line.text, style = MaterialTheme.typography.bodyLarge,
                        fontWeight = if (highlighted) FontWeight.SemiBold else FontWeight.Normal,
                        color = when {
                            !enabled -> colors.onSurface.copy(alpha = 0.38f)
                            highlighted -> colors.onSurface
                            else -> colors.onSurfaceVariant
                        })
                }
            }
        }
        error?.let { Text(it, color = colors.error, style = MaterialTheme.typography.bodySmall) }
        CalibrationPlayback(position, durationMs, onSeek)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            if (!preview) {
                TextButton(enabled = !saving, onClick = {
                    val shift = if (step == CalibrationStep.End) firstVoice - lines[firstIndex].timeMs else offsetMs.toLong()
                    onSeek((lines[selected].timeMs + shift - 4000L).coerceIn(0L, durationMs))
                }) { Text("Seek near line") }
            }
            TextButton(enabled = !saving, onClick = onTogglePlayback) { Text(if (isPlaying) "Pause" else "Play") }
        }
    }
}

@Composable
private fun CalibrationPlayback(position: State<Long>, durationMs: Long, onSeek: (Long) -> Unit) {
    var scrub by remember { mutableStateOf<Long?>(null) }
    val seconds by remember(position) { derivedStateOf { (scrub ?: position.value) / 1000 } }
    Text("${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}", style = MaterialTheme.typography.labelMedium)
    RexySeekBar(position, durationMs, 1f, onSeek, { scrub = it },
        Modifier.fillMaxWidth().semantics {
            contentDescription = "Playback position"
            val range = 0f..durationMs.toFloat()
            progressBarRangeInfo = ProgressBarRangeInfo(position.value.toFloat().coerceIn(range), range)
            setProgress { target ->
                onSeek(target.coerceIn(range).toLong())
                true
            }
        })
}
