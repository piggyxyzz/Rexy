package com.rex.rexy.feature.settings

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.unit.dp
import com.rex.rexy.ui.player.RexyPlayerSheet
import com.rex.rexy.ui.theme.RexyTheme
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

private data class EncounterLine(val text: String, val revealAtMs: Long)

private val versionEncounter = listOf(
    EncounterLine("That's the version number.", 500),
    EncounterLine("It tells you the version.", 2_500),
    EncounterLine("Remarkable technology, really.", 4_800),
    EncounterLine("Anyway...", 7_500),
    EncounterLine("You're not supposed to be here.", 10_500)
)

@Composable
internal fun HiddenEntrySheet(onDismiss: () -> Unit) {
    var revealed by remember { mutableIntStateOf(0) }
    RexyTheme(darkTheme = true) {
        RexyPlayerSheet(
            title = "rexy.",
            panelTint = rememberUpdatedState(MaterialTheme.colorScheme.surfaceContainerHigh),
            onDismiss = onDismiss,
            onOpened = { playEncounter(versionEncounter) { revealed = it } },
            showCloseButton = true
        ) {
            EncounterDialogue(versionEncounter, revealed)
        }
    }
}

private suspend fun playEncounter(lines: List<EncounterLine>, onReveal: (Int) -> Unit) {
    val motion = currentCoroutineContext()[MotionDurationScale]
    var revealed = 0
    snapshotFlow { motion?.scaleFactor == 0f }.collectLatest { reduceMotion ->
        if (reduceMotion) {
            revealed = lines.size
            onReveal(revealed)
        } else {
            for (index in revealed until lines.size) {
                val previousReveal = lines.getOrNull(index - 1)?.revealAtMs ?: 0L
                delay(lines[index].revealAtMs - previousReveal)
                revealed = index + 1
                onReveal(revealed)
            }
        }
    }
}

@Composable
private fun EncounterDialogue(lines: List<EncounterLine>, revealed: Int) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
        lines.forEachIndexed { index, line ->
            val visible = index < revealed
            val progress by animateFloatAsState(if (visible) 1f else 0f, tween(450), label = "Dialogue line")
            Text(
                text = line.text,
                modifier = Modifier.padding(top = if (index == 0) 0.dp else 10.dp)
                    .graphicsLayer {
                        alpha = progress
                        translationY = 6.dp.toPx() * (1f - progress)
                    }
                    .then(if (visible) Modifier else Modifier.clearAndSetSemantics { hideFromAccessibility() }),
                style = MaterialTheme.typography.bodyLarge
            )
        }
    }
}
